pub mod noise;
#[cfg(target_arch = "x86_64")]
pub mod simd512;

use noise::{Normal, Octave, Perlin};
use std::ffi::c_void;

type JniEnv = *mut *const *const c_void;
type JObject = *mut c_void;
const GET_ARRAY_LENGTH: usize = 171;
const GET_PRIMITIVE_ARRAY_CRITICAL: usize = 222;
const RELEASE_PRIMITIVE_ARRAY_CRITICAL: usize = 223;
const JNI_ABORT: i32 = 2;

unsafe fn fn_at(env: JniEnv, index: usize) -> *const c_void {
    unsafe { *(*env).add(index) }
}

unsafe fn array_length(env: JniEnv, array: JObject) -> usize {
    let f: extern "system" fn(JniEnv, JObject) -> i32 = unsafe { std::mem::transmute(fn_at(env, GET_ARRAY_LENGTH)) };
    f(env, array).max(0) as usize
}

unsafe fn critical(env: JniEnv, array: JObject) -> *mut c_void {
    let f: extern "system" fn(JniEnv, JObject, *mut u8) -> *mut c_void =
        unsafe { std::mem::transmute(fn_at(env, GET_PRIMITIVE_ARRAY_CRITICAL)) };
    f(env, array, std::ptr::null_mut())
}

unsafe fn release(env: JniEnv, array: JObject, ptr: *mut c_void, mode: i32) {
    let f: extern "system" fn(JniEnv, JObject, *mut c_void, i32) =
        unsafe { std::mem::transmute(fn_at(env, RELEASE_PRIMITIVE_ARRAY_CRITICAL)) };
    f(env, array, ptr, mode)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_admany_lc2h_worldgen_noise_NativeNoise_createPerlin(
    env: JniEnv,
    _class: JObject,
    input_factor: f64,
    value_factor: f64,
    amplitudes: JObject,
    present: JObject,
    origins: JObject,
    perms: JObject,
) -> i64 {
    unsafe {
        let levels = array_length(env, amplitudes);
        if array_length(env, present) < levels
            || array_length(env, origins) < levels * 3
            || array_length(env, perms) < levels * 256
        {
            return 0;
        }
        let mut amps = vec![0.0f64; levels];
        let mut flags = vec![0u8; levels];
        let mut orig = vec![0.0f64; levels * 3];
        let mut perm = vec![0u8; levels * 256];
        copy_from::<f64>(env, amplitudes, &mut amps);
        copy_from::<u8>(env, present, &mut flags);
        copy_from::<f64>(env, origins, &mut orig);
        copy_from::<u8>(env, perms, &mut perm);
        let mut octaves = Vec::with_capacity(levels);
        for i in 0..levels {
            if flags[i] != 0 {
                let mut p = [0u8; 256];
                p.copy_from_slice(&perm[i * 256..(i + 1) * 256]);
                octaves.push(Some(Octave::new(p, orig[i * 3], orig[i * 3 + 1], orig[i * 3 + 2])));
            } else {
                octaves.push(None);
            }
        }
        Box::into_raw(Box::new(Perlin::new(octaves, amps, input_factor, value_factor))) as i64
    }
}

unsafe fn copy_from<T: Copy>(env: JniEnv, array: JObject, out: &mut [T]) {
    unsafe {
        let ptr = critical(env, array) as *const T;
        if !ptr.is_null() {
            std::ptr::copy_nonoverlapping(ptr, out.as_mut_ptr(), out.len());
            release(env, array, ptr as *mut c_void, JNI_ABORT);
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_admany_lc2h_worldgen_noise_NativeNoise_createNormal(
    _env: JniEnv,
    _class: JObject,
    first: i64,
    second: i64,
    value_factor: f64,
) -> i64 {
    if first == 0 || second == 0 {
        return 0;
    }
    let a = unsafe { Box::from_raw(first as *mut Perlin) };
    let b = unsafe { Box::from_raw(second as *mut Perlin) };
    Box::into_raw(Box::new(Normal::new(*a, *b, value_factor))) as i64
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_admany_lc2h_worldgen_noise_NativeNoise_normalBatch(
    env: JniEnv,
    _class: JObject,
    handle: i64,
    xyz: JObject,
    out: JObject,
    n: i32,
) {
    if handle == 0 || n <= 0 {
        return;
    }
    let normal = unsafe { &*(handle as *const Normal) };
    let n = n as usize;
    unsafe {
        if array_length(env, xyz) < n * 3 || array_length(env, out) < n {
            return;
        }
    }
    thread_local! {
        static BUF: std::cell::RefCell<Vec<f64>> = const { std::cell::RefCell::new(Vec::new()) };
    }
    BUF.with(|cell| {
        let mut buf = cell.borrow_mut();
        if buf.len() < n * 5 {
            buf.resize(n * 5, 0.0);
        }
        let (xs, rest) = buf.split_at_mut(n);
        let (ys, rest) = rest.split_at_mut(n);
        let (zs, rest) = rest.split_at_mut(n);
        let (res, rest) = rest.split_at_mut(n);
        let scratch = &mut rest[..n];
        unsafe {
            let src = critical(env, xyz) as *const f64;
            if src.is_null() {
                return;
            }
            for i in 0..n {
                xs[i] = *src.add(i * 3);
                ys[i] = *src.add(i * 3 + 1);
                zs[i] = *src.add(i * 3 + 2);
            }
            release(env, xyz, src as *mut c_void, JNI_ABORT);
        }
        normal.values(xs, ys, zs, res, scratch);
        unsafe {
            let dst = critical(env, out) as *mut f64;
            if dst.is_null() {
                return;
            }
            std::ptr::copy_nonoverlapping(res.as_ptr(), dst, n);
            release(env, out, dst as *mut c_void, 0);
        }
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_admany_lc2h_worldgen_noise_NativeNoise_normalValue(
    _env: JniEnv,
    _class: JObject,
    handle: i64,
    x: f64,
    y: f64,
    z: f64,
) -> f64 {
    if handle == 0 {
        return 0.0;
    }
    unsafe { &*(handle as *const Normal) }.value(x, y, z)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_admany_lc2h_worldgen_noise_NativeNoise_abiVersion(_env: JniEnv, _class: JObject) -> i32 {
    2
}

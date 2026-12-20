const GRADIENT: [[f64; 3]; 16] = [
    [1.0, 1.0, 0.0],
    [-1.0, 1.0, 0.0],
    [1.0, -1.0, 0.0],
    [-1.0, -1.0, 0.0],
    [1.0, 0.0, 1.0],
    [-1.0, 0.0, 1.0],
    [1.0, 0.0, -1.0],
    [-1.0, 0.0, -1.0],
    [0.0, 1.0, 1.0],
    [0.0, -1.0, 1.0],
    [0.0, 1.0, -1.0],
    [0.0, -1.0, -1.0],
    [1.0, 1.0, 0.0],
    [0.0, -1.0, 1.0],
    [-1.0, 1.0, 0.0],
    [0.0, -1.0, -1.0],
];

#[inline(always)]
fn floor_i32(d: f64) -> i32 {
    let i = d as i32;
    if d < i as f64 { i.wrapping_sub(1) } else { i }
}

#[inline(always)]
fn lfloor(d: f64) -> i64 {
    let i = d as i64;
    if d < i as f64 { i.wrapping_sub(1) } else { i }
}

#[inline(always)]
fn lerp(delta: f64, a: f64, b: f64) -> f64 {
    a + delta * (b - a)
}

#[inline(always)]
fn lerp2(dx: f64, dy: f64, a: f64, b: f64, c: f64, d: f64) -> f64 {
    lerp(dy, lerp(dx, a, b), lerp(dx, c, d))
}

#[inline(always)]
#[allow(clippy::too_many_arguments)]
fn lerp3(dx: f64, dy: f64, dz: f64, a: f64, b: f64, c: f64, d: f64, e: f64, f: f64, g: f64, h: f64) -> f64 {
    lerp(dz, lerp2(dx, dy, a, b, c, d), lerp2(dx, dy, e, f, g, h))
}

#[inline(always)]
fn smoothstep(d: f64) -> f64 {
    d * d * d * (d * (d * 6.0 - 15.0) + 10.0)
}

#[inline(always)]
fn grad_dot(hash: u32, x: f64, y: f64, z: f64) -> f64 {
    let g = &GRADIENT[(hash & 15) as usize];
    g[0] * x + g[1] * y + g[2] * z
}

#[inline(always)]
pub fn wrap(d: f64) -> f64 {
    d - (lfloor(d / 3.3554432E7 + 0.5) as f64) * 3.3554432E7
}

pub struct Octave {
    p: [u8; 256],
    pub(crate) p32: [i32; 256],
    pub(crate) xo: f64,
    pub(crate) yo: f64,
    pub(crate) zo: f64,
}

impl Octave {
    pub fn new(p: [u8; 256], xo: f64, yo: f64, zo: f64) -> Self {
        let mut p32 = [0i32; 256];
        for i in 0..256 {
            p32[i] = p[i] as i32;
        }
        Octave { p, p32, xo, yo, zo }
    }

    #[inline(always)]
    fn p(&self, i: i32) -> i32 {
        self.p[(i & 0xFF) as usize] as i32
    }

    #[inline(always)]
    pub fn noise(&self, x: f64, y: f64, z: f64) -> f64 {
        let d5 = x + self.xo;
        let d6 = y + self.yo;
        let d7 = z + self.zo;
        let i8 = floor_i32(d5);
        let i9 = floor_i32(d6);
        let i10 = floor_i32(d7);
        let d11 = d5 - i8 as f64;
        let d12 = d6 - i9 as f64;
        let d13 = d7 - i10 as f64;

        self.sample_and_lerp(i8, i9, i10, d11, d12 - 0.0, d13, d12)
    }

    #[inline(always)]
    #[allow(clippy::too_many_arguments)]
    fn sample_and_lerp(&self, x: i32, y: i32, z: i32, dx: f64, dy: f64, dz: f64, dy_orig: f64) -> f64 {
        let i7 = self.p(x);
        let i8 = self.p(x.wrapping_add(1));
        let i9 = self.p(i7.wrapping_add(y));
        let i10 = self.p(i7.wrapping_add(y).wrapping_add(1));
        let i11 = self.p(i8.wrapping_add(y));
        let i12 = self.p(i8.wrapping_add(y).wrapping_add(1));
        let d13 = grad_dot(self.p(i9.wrapping_add(z)) as u32, dx, dy, dz);
        let d14 = grad_dot(self.p(i11.wrapping_add(z)) as u32, dx - 1.0, dy, dz);
        let d15 = grad_dot(self.p(i10.wrapping_add(z)) as u32, dx, dy - 1.0, dz);
        let d16 = grad_dot(self.p(i12.wrapping_add(z)) as u32, dx - 1.0, dy - 1.0, dz);
        let d17 = grad_dot(self.p(i9.wrapping_add(z).wrapping_add(1)) as u32, dx, dy, dz - 1.0);
        let d18 = grad_dot(self.p(i11.wrapping_add(z).wrapping_add(1)) as u32, dx - 1.0, dy, dz - 1.0);
        let d19 = grad_dot(self.p(i10.wrapping_add(z).wrapping_add(1)) as u32, dx, dy - 1.0, dz - 1.0);
        let d20 = grad_dot(self.p(i12.wrapping_add(z).wrapping_add(1)) as u32, dx - 1.0, dy - 1.0, dz - 1.0);
        let d21 = smoothstep(dx);
        let d22 = smoothstep(dy_orig);
        let d23 = smoothstep(dz);
        lerp3(d21, d22, d23, d13, d14, d15, d16, d17, d18, d19, d20)
    }
}

pub struct Perlin {
    pub(crate) levels: Vec<Option<Octave>>,
    pub(crate) amplitudes: Vec<f64>,
    pub(crate) lowest_freq_input_factor: f64,
    pub(crate) lowest_freq_value_factor: f64,
}

impl Perlin {
    pub fn new(levels: Vec<Option<Octave>>, amplitudes: Vec<f64>, input_factor: f64, value_factor: f64) -> Self {
        Perlin { levels, amplitudes, lowest_freq_input_factor: input_factor, lowest_freq_value_factor: value_factor }
    }

    #[inline(always)]
    pub fn value(&self, x: f64, y: f64, z: f64) -> f64 {
        let mut d6 = 0.0f64;
        let mut d7 = self.lowest_freq_input_factor;
        let mut d8 = self.lowest_freq_value_factor;
        for (i, level) in self.levels.iter().enumerate() {
            if let Some(oct) = level {
                let d11 = oct.noise(wrap(x * d7), wrap(y * d7), wrap(z * d7));
                d6 += self.amplitudes[i] * d11 * d8;
            }
            d7 *= 2.0;
            d8 /= 2.0;
        }
        d6
    }

    #[inline(always)]
    pub(crate) fn values_into(&self, xs: &[f64], ys: &[f64], zs: &[f64], scale: f64, acc: &mut [f64]) {
        let n = acc.len();
        for v in acc.iter_mut() {
            *v = 0.0;
        }
        let mut d7 = self.lowest_freq_input_factor;
        let mut d8 = self.lowest_freq_value_factor;
        for (i, level) in self.levels.iter().enumerate() {
            if let Some(oct) = level {
                let amp = self.amplitudes[i];
                let full = 0;
                for k in full..n {
                    let (x, y, z) = if scale == 1.0 {
                        (xs[k], ys[k], zs[k])
                    } else {
                        (xs[k] * scale, ys[k] * scale, zs[k] * scale)
                    };
                    let d11 = oct.noise(wrap(x * d7), wrap(y * d7), wrap(z * d7));
                    acc[k] += amp * d11 * d8;
                }
            }
            d7 *= 2.0;
            d8 /= 2.0;
        }
    }
}

pub static NO_AVX512: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

pub const INPUT_FACTOR: f64 = 1.0181268882175227;

pub struct Normal {
    first: Perlin,
    second: Perlin,
    value_factor: f64,
    #[cfg(target_arch = "x86_64")]
    lanes: Option<crate::simd512::OctLanes>,
}

#[cfg(target_arch = "x86_64")]
fn has_avx512() -> bool {
    !NO_AVX512.load(std::sync::atomic::Ordering::Relaxed)
        && std::is_x86_feature_detected!("avx512f")
        && std::is_x86_feature_detected!("avx512dq")
        && std::is_x86_feature_detected!("avx512vl")
        && std::is_x86_feature_detected!("avx2")
}

impl Normal {
    pub fn new(first: Perlin, second: Perlin, value_factor: f64) -> Self {
        #[cfg(target_arch = "x86_64")]
        {
            let lanes = if has_avx512() { crate::simd512::OctLanes::build(&first, &second) } else { None };
            Normal { first, second, value_factor, lanes }
        }
        #[cfg(not(target_arch = "x86_64"))]
        {
            Normal { first, second, value_factor }
        }
    }

    pub fn value(&self, x: f64, y: f64, z: f64) -> f64 {
        #[cfg(target_arch = "x86_64")]
        {
            if let Some(lanes) = &self.lanes {
                return unsafe { crate::simd512::normal_value_lanes(lanes, x, y, z, INPUT_FACTOR, self.value_factor) };
            }
        }
        self.value_scalar(x, y, z)
    }

    pub fn value_scalar(&self, x: f64, y: f64, z: f64) -> f64 {
        let d3 = x * INPUT_FACTOR;
        let d4 = y * INPUT_FACTOR;
        let d5 = z * INPUT_FACTOR;
        (self.first.value(x, y, z) + self.second.value(d3, d4, d5)) * self.value_factor
    }

    #[inline(always)]
    fn values_impl(&self, xs: &[f64], ys: &[f64], zs: &[f64], out: &mut [f64], scratch: &mut [f64]) {
        self.first.values_into(xs, ys, zs, 1.0, out);
        self.second.values_into(xs, ys, zs, INPUT_FACTOR, scratch);
        for k in 0..out.len() {
            out[k] = (out[k] + scratch[k]) * self.value_factor;
        }
    }

    #[cfg(target_arch = "x86_64")]
    #[target_feature(enable = "avx2")]
    unsafe fn values_avx2(&self, xs: &[f64], ys: &[f64], zs: &[f64], out: &mut [f64], scratch: &mut [f64]) {
        self.values_impl(xs, ys, zs, out, scratch)
    }

    #[cfg(target_arch = "x86_64")]
    #[target_feature(enable = "avx512f,avx512dq,avx512vl,avx2")]
    unsafe fn values_avx512(&self, xs: &[f64], ys: &[f64], zs: &[f64], out: &mut [f64], scratch: &mut [f64]) {
        unsafe {
            crate::simd512::perlin_values_into(&self.first, xs, ys, zs, 1.0, out);
            crate::simd512::perlin_values_into(&self.second, xs, ys, zs, INPUT_FACTOR, scratch);
        }
        for k in 0..out.len() {
            out[k] = (out[k] + scratch[k]) * self.value_factor;
        }
    }

    pub fn values(&self, xs: &[f64], ys: &[f64], zs: &[f64], out: &mut [f64], scratch: &mut [f64]) {
        #[cfg(target_arch = "x86_64")]
        {
            if !NO_AVX512.load(std::sync::atomic::Ordering::Relaxed)
                && std::is_x86_feature_detected!("avx512f")
                && std::is_x86_feature_detected!("avx512dq")
                && std::is_x86_feature_detected!("avx512vl")
            {
                unsafe { self.values_avx512(xs, ys, zs, out, scratch) };
                return;
            }
            if std::is_x86_feature_detected!("avx2") {
                unsafe { self.values_avx2(xs, ys, zs, out, scratch) };
                return;
            }
        }
        self.values_impl(xs, ys, zs, out, scratch)
    }
}

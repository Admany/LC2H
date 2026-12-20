use crate::noise::{Octave, Perlin};
use core::arch::x86_64::*;

const G0: [f64; 16] = [1.0, -1.0, 1.0, -1.0, 1.0, -1.0, 1.0, -1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, -1.0, 0.0];
const G1: [f64; 16] = [1.0, 1.0, -1.0, -1.0, 0.0, 0.0, 0.0, 0.0, 1.0, -1.0, 1.0, -1.0, 1.0, -1.0, 1.0, -1.0];
const G2: [f64; 16] = [0.0, 0.0, 0.0, 0.0, 1.0, 1.0, -1.0, -1.0, 1.0, 1.0, -1.0, -1.0, 0.0, 1.0, 0.0, -1.0];

const FLOOR: i32 = _MM_FROUND_TO_NEG_INF | _MM_FROUND_NO_EXC;

#[inline]
#[target_feature(enable = "avx512f,avx512dq,avx512vl,avx2")]
fn wrap8(d: __m512d) -> __m512d {
    let c = _mm512_set1_pd(3.3554432E7);
    let q = _mm512_add_pd(_mm512_div_pd(d, c), _mm512_set1_pd(0.5));
    let f = _mm512_roundscale_pd::<FLOOR>(q);
    _mm512_sub_pd(d, _mm512_mul_pd(f, c))
}

#[inline]
#[target_feature(enable = "avx512f,avx512dq,avx512vl,avx2")]
fn smooth8(d: __m512d) -> __m512d {
    let ddd = _mm512_mul_pd(_mm512_mul_pd(d, d), d);
    let inner = _mm512_sub_pd(_mm512_mul_pd(d, _mm512_set1_pd(6.0)), _mm512_set1_pd(15.0));
    let poly = _mm512_add_pd(_mm512_mul_pd(d, inner), _mm512_set1_pd(10.0));
    _mm512_mul_pd(ddd, poly)
}

#[inline]
#[target_feature(enable = "avx512f,avx512dq,avx512vl,avx2")]
fn lerp8(t: __m512d, a: __m512d, b: __m512d) -> __m512d {
    _mm512_add_pd(a, _mm512_mul_pd(t, _mm512_sub_pd(b, a)))
}

struct Grad {
    g0lo: __m512d,
    g0hi: __m512d,
    g1lo: __m512d,
    g1hi: __m512d,
    g2lo: __m512d,
    g2hi: __m512d,
}

#[inline]
#[target_feature(enable = "avx512f,avx512dq,avx512vl,avx2")]
fn grad_dot8(g: &Grad, hash: __m256i, x: __m512d, y: __m512d, z: __m512d) -> __m512d {
    let idx = _mm512_cvtepi32_epi64(_mm256_and_si256(hash, _mm256_set1_epi32(15)));
    let a = _mm512_permutex2var_pd(g.g0lo, idx, g.g0hi);
    let b = _mm512_permutex2var_pd(g.g1lo, idx, g.g1hi);
    let c = _mm512_permutex2var_pd(g.g2lo, idx, g.g2hi);
    _mm512_add_pd(_mm512_add_pd(_mm512_mul_pd(a, x), _mm512_mul_pd(b, y)), _mm512_mul_pd(c, z))
}

#[inline]
#[target_feature(enable = "avx512f,avx512dq,avx512vl,avx2")]
unsafe fn perm8(table: &[i32; 256], idx: __m256i) -> __m256i {
    let masked = _mm256_and_si256(idx, _mm256_set1_epi32(0xFF));
    unsafe { _mm256_i32gather_epi32::<4>(table.as_ptr(), masked) }
}

#[inline]
#[target_feature(enable = "avx512f,avx512dq,avx512vl,avx2")]
unsafe fn noise8(oct: &Octave, g: &Grad, x: __m512d, y: __m512d, z: __m512d) -> __m512d {
    let d5 = _mm512_add_pd(x, _mm512_set1_pd(oct.xo));
    let d6 = _mm512_add_pd(y, _mm512_set1_pd(oct.yo));
    let d7 = _mm512_add_pd(z, _mm512_set1_pd(oct.zo));
    let f5 = _mm512_roundscale_pd::<FLOOR>(d5);
    let f6 = _mm512_roundscale_pd::<FLOOR>(d6);
    let f7 = _mm512_roundscale_pd::<FLOOR>(d7);
    let ix = _mm512_cvtpd_epi32(f5);
    let iy = _mm512_cvtpd_epi32(f6);
    let iz = _mm512_cvtpd_epi32(f7);
    let dx = _mm512_sub_pd(d5, f5);
    let dy0 = _mm512_sub_pd(d6, f6);
    let dz = _mm512_sub_pd(d7, f7);
    let dy = _mm512_sub_pd(dy0, _mm512_setzero_pd());

    let one = _mm256_set1_epi32(1);
    let t = &oct.p32;
    unsafe {
        let i7 = perm8(t, ix);
        let i8 = perm8(t, _mm256_add_epi32(ix, one));
        let i7y = _mm256_add_epi32(i7, iy);
        let i8y = _mm256_add_epi32(i8, iy);
        let i9 = perm8(t, i7y);
        let i10 = perm8(t, _mm256_add_epi32(i7y, one));
        let i11 = perm8(t, i8y);
        let i12 = perm8(t, _mm256_add_epi32(i8y, one));
        let i9z = _mm256_add_epi32(i9, iz);
        let i10z = _mm256_add_epi32(i10, iz);
        let i11z = _mm256_add_epi32(i11, iz);
        let i12z = _mm256_add_epi32(i12, iz);
        let h13 = perm8(t, i9z);
        let h14 = perm8(t, i11z);
        let h15 = perm8(t, i10z);
        let h16 = perm8(t, i12z);
        let h17 = perm8(t, _mm256_add_epi32(i9z, one));
        let h18 = perm8(t, _mm256_add_epi32(i11z, one));
        let h19 = perm8(t, _mm256_add_epi32(i10z, one));
        let h20 = perm8(t, _mm256_add_epi32(i12z, one));

        let one_d = _mm512_set1_pd(1.0);
        let dx1 = _mm512_sub_pd(dx, one_d);
        let dy1 = _mm512_sub_pd(dy, one_d);
        let dz1 = _mm512_sub_pd(dz, one_d);
        let d13 = grad_dot8(g, h13, dx, dy, dz);
        let d14 = grad_dot8(g, h14, dx1, dy, dz);
        let d15 = grad_dot8(g, h15, dx, dy1, dz);
        let d16 = grad_dot8(g, h16, dx1, dy1, dz);
        let d17 = grad_dot8(g, h17, dx, dy, dz1);
        let d18 = grad_dot8(g, h18, dx1, dy, dz1);
        let d19 = grad_dot8(g, h19, dx, dy1, dz1);
        let d20 = grad_dot8(g, h20, dx1, dy1, dz1);
        let s21 = smooth8(dx);
        let s22 = smooth8(dy0);
        let s23 = smooth8(dz);

        let l0 = lerp8(s22, lerp8(s21, d13, d14), lerp8(s21, d15, d16));
        let l1 = lerp8(s22, lerp8(s21, d17, d18), lerp8(s21, d19, d20));
        lerp8(s23, l0, l1)
    }
}

pub struct LaneGroup {
    xo: [f64; 8],
    yo: [f64; 8],
    zo: [f64; 8],
    freq: [f64; 8],
    off: [i32; 8],
    second: u8,
}

pub struct OctLanes {
    groups: Vec<LaneGroup>,
    table: Vec<i32>,
    amp: Vec<f64>,
    scale: Vec<f64>,
    first_count: usize,
    lane_count: usize,
}

impl OctLanes {
    pub fn build(first: &Perlin, second: &Perlin) -> Option<OctLanes> {
        let mut lanes: Vec<(&Octave, f64, f64, f64, bool)> = Vec::new();
        for (p, is_second) in [(first, false), (second, true)] {
            let mut d7 = p.lowest_freq_input_factor;
            let mut d8 = p.lowest_freq_value_factor;
            for (i, level) in p.levels.iter().enumerate() {
                if let Some(oct) = level {
                    lanes.push((oct, d7, p.amplitudes[i], d8, is_second));
                }
                d7 *= 2.0;
                d8 /= 2.0;
            }
        }
        let first_count = lanes.iter().filter(|l| !l.4).count();
        let lane_count = lanes.len();
        if lane_count > 64 {
            return None;
        }
        let mut table = Vec::with_capacity(lane_count.max(1) * 256);
        let mut amp = Vec::with_capacity(lane_count);
        let mut scale = Vec::with_capacity(lane_count);
        for l in &lanes {
            table.extend_from_slice(&l.0.p32);
            amp.push(l.2);
            scale.push(l.3);
        }
        if table.is_empty() {
            table.extend_from_slice(&[0i32; 256]);
        }
        let mut groups = Vec::new();
        let mut start = 0;
        while start < lane_count {
            let mut g = LaneGroup { xo: [0.0; 8], yo: [0.0; 8], zo: [0.0; 8], freq: [0.0; 8], off: [0; 8], second: 0 };
            for k in 0..8 {
                let idx = start + k;
                if idx < lane_count {
                    let l = &lanes[idx];
                    g.xo[k] = l.0.xo;
                    g.yo[k] = l.0.yo;
                    g.zo[k] = l.0.zo;
                    g.freq[k] = l.1;
                    g.off[k] = (idx * 256) as i32;
                    if l.4 {
                        g.second |= 1 << k;
                    }
                }
            }
            groups.push(g);
            start += 8;
        }
        Some(OctLanes { groups, table, amp, scale, first_count, lane_count })
    }
}

#[inline]
#[target_feature(enable = "avx512f,avx512dq,avx512vl,avx2")]
unsafe fn perm8_off(table: &[i32], off: __m256i, idx: __m256i) -> __m256i {
    let masked = _mm256_add_epi32(_mm256_and_si256(idx, _mm256_set1_epi32(0xFF)), off);
    unsafe { _mm256_i32gather_epi32::<4>(table.as_ptr(), masked) }
}

#[target_feature(enable = "avx512f,avx512dq,avx512vl,avx2")]
pub unsafe fn normal_value_lanes(l: &OctLanes, x: f64, y: f64, z: f64, input_factor: f64, value_factor: f64) -> f64 {
    let g = unsafe {
        Grad {
            g0lo: _mm512_loadu_pd(G0.as_ptr()),
            g0hi: _mm512_loadu_pd(G0.as_ptr().add(8)),
            g1lo: _mm512_loadu_pd(G1.as_ptr()),
            g1hi: _mm512_loadu_pd(G1.as_ptr().add(8)),
            g2lo: _mm512_loadu_pd(G2.as_ptr()),
            g2hi: _mm512_loadu_pd(G2.as_ptr().add(8)),
        }
    };
    let x2 = x * input_factor;
    let y2 = y * input_factor;
    let z2 = z * input_factor;
    let mut values = [0.0f64; 64];
    let t = l.table.as_slice();
    for (gi, grp) in l.groups.iter().enumerate() {
        unsafe {
            let m = grp.second as __mmask8;
            let bx = _mm512_mask_blend_pd(m, _mm512_set1_pd(x), _mm512_set1_pd(x2));
            let by = _mm512_mask_blend_pd(m, _mm512_set1_pd(y), _mm512_set1_pd(y2));
            let bz = _mm512_mask_blend_pd(m, _mm512_set1_pd(z), _mm512_set1_pd(z2));
            let f = _mm512_loadu_pd(grp.freq.as_ptr());
            let wx = wrap8(_mm512_mul_pd(bx, f));
            let wy = wrap8(_mm512_mul_pd(by, f));
            let wz = wrap8(_mm512_mul_pd(bz, f));
            let d5 = _mm512_add_pd(wx, _mm512_loadu_pd(grp.xo.as_ptr()));
            let d6 = _mm512_add_pd(wy, _mm512_loadu_pd(grp.yo.as_ptr()));
            let d7 = _mm512_add_pd(wz, _mm512_loadu_pd(grp.zo.as_ptr()));
            let f5 = _mm512_roundscale_pd::<FLOOR>(d5);
            let f6 = _mm512_roundscale_pd::<FLOOR>(d6);
            let f7 = _mm512_roundscale_pd::<FLOOR>(d7);
            let ix = _mm512_cvtpd_epi32(f5);
            let iy = _mm512_cvtpd_epi32(f6);
            let iz = _mm512_cvtpd_epi32(f7);
            let dx = _mm512_sub_pd(d5, f5);
            let dy0 = _mm512_sub_pd(d6, f6);
            let dz = _mm512_sub_pd(d7, f7);
            let dy = _mm512_sub_pd(dy0, _mm512_setzero_pd());
            let off = _mm256_loadu_si256(grp.off.as_ptr() as *const __m256i);
            let one = _mm256_set1_epi32(1);
            let i7 = perm8_off(t, off, ix);
            let i8 = perm8_off(t, off, _mm256_add_epi32(ix, one));
            let i7y = _mm256_add_epi32(i7, iy);
            let i8y = _mm256_add_epi32(i8, iy);
            let i9 = perm8_off(t, off, i7y);
            let i10 = perm8_off(t, off, _mm256_add_epi32(i7y, one));
            let i11 = perm8_off(t, off, i8y);
            let i12 = perm8_off(t, off, _mm256_add_epi32(i8y, one));
            let i9z = _mm256_add_epi32(i9, iz);
            let i10z = _mm256_add_epi32(i10, iz);
            let i11z = _mm256_add_epi32(i11, iz);
            let i12z = _mm256_add_epi32(i12, iz);
            let h13 = perm8_off(t, off, i9z);
            let h14 = perm8_off(t, off, i11z);
            let h15 = perm8_off(t, off, i10z);
            let h16 = perm8_off(t, off, i12z);
            let h17 = perm8_off(t, off, _mm256_add_epi32(i9z, one));
            let h18 = perm8_off(t, off, _mm256_add_epi32(i11z, one));
            let h19 = perm8_off(t, off, _mm256_add_epi32(i10z, one));
            let h20 = perm8_off(t, off, _mm256_add_epi32(i12z, one));
            let one_d = _mm512_set1_pd(1.0);
            let dx1 = _mm512_sub_pd(dx, one_d);
            let dy1 = _mm512_sub_pd(dy, one_d);
            let dz1 = _mm512_sub_pd(dz, one_d);
            let d13 = grad_dot8(&g, h13, dx, dy, dz);
            let d14 = grad_dot8(&g, h14, dx1, dy, dz);
            let d15 = grad_dot8(&g, h15, dx, dy1, dz);
            let d16 = grad_dot8(&g, h16, dx1, dy1, dz);
            let d17 = grad_dot8(&g, h17, dx, dy, dz1);
            let d18 = grad_dot8(&g, h18, dx1, dy, dz1);
            let d19 = grad_dot8(&g, h19, dx, dy1, dz1);
            let d20 = grad_dot8(&g, h20, dx1, dy1, dz1);
            let s21 = smooth8(dx);
            let s22 = smooth8(dy0);
            let s23 = smooth8(dz);
            let l0 = lerp8(s22, lerp8(s21, d13, d14), lerp8(s21, d15, d16));
            let l1 = lerp8(s22, lerp8(s21, d17, d18), lerp8(s21, d19, d20));
            let v = lerp8(s23, l0, l1);
            _mm512_storeu_pd(values.as_mut_ptr().add(gi * 8), v);
        }
    }
    let mut a = 0.0f64;
    for i in 0..l.first_count {
        a += l.amp[i] * values[i] * l.scale[i];
    }
    let mut b = 0.0f64;
    for i in l.first_count..l.lane_count {
        b += l.amp[i] * values[i] * l.scale[i];
    }
    (a + b) * value_factor
}

#[target_feature(enable = "avx512f,avx512dq,avx512vl,avx2")]
pub unsafe fn perlin_values_into(p: &Perlin, xs: &[f64], ys: &[f64], zs: &[f64], scale: f64, acc: &mut [f64]) {
    let n = acc.len();
    let full = n - n % 8;
    if full == 0 {
        p.values_into(xs, ys, zs, scale, acc);
        return;
    }
    let g = unsafe {
        Grad {
            g0lo: _mm512_loadu_pd(G0.as_ptr()),
            g0hi: _mm512_loadu_pd(G0.as_ptr().add(8)),
            g1lo: _mm512_loadu_pd(G1.as_ptr()),
            g1hi: _mm512_loadu_pd(G1.as_ptr().add(8)),
            g2lo: _mm512_loadu_pd(G2.as_ptr()),
            g2hi: _mm512_loadu_pd(G2.as_ptr().add(8)),
        }
    };

    if full < n {
        p.values_into(&xs[full..], &ys[full..], &zs[full..], scale, &mut acc[full..]);
    }
    let scaled = scale != 1.0;
    let sv = _mm512_set1_pd(scale);
    let mut k0 = 0;
    while k0 < full {
        unsafe {
            let mut x = _mm512_loadu_pd(xs.as_ptr().add(k0));
            let mut y = _mm512_loadu_pd(ys.as_ptr().add(k0));
            let mut z = _mm512_loadu_pd(zs.as_ptr().add(k0));
            if scaled {
                x = _mm512_mul_pd(x, sv);
                y = _mm512_mul_pd(y, sv);
                z = _mm512_mul_pd(z, sv);
            }
            let mut sum = _mm512_setzero_pd();
            let mut d7 = p.lowest_freq_input_factor;
            let mut d8 = p.lowest_freq_value_factor;
            for (i, level) in p.levels.iter().enumerate() {
                if let Some(oct) = level {
                    let f = _mm512_set1_pd(d7);
                    let wx = wrap8(_mm512_mul_pd(x, f));
                    let wy = wrap8(_mm512_mul_pd(y, f));
                    let wz = wrap8(_mm512_mul_pd(z, f));
                    let v = noise8(oct, &g, wx, wy, wz);

                    let term = _mm512_mul_pd(_mm512_mul_pd(_mm512_set1_pd(p.amplitudes[i]), v), _mm512_set1_pd(d8));
                    sum = _mm512_add_pd(sum, term);
                }
                d7 *= 2.0;
                d8 /= 2.0;
            }
            _mm512_storeu_pd(acc.as_mut_ptr().add(k0), sum);
        }
        k0 += 8;
    }
}

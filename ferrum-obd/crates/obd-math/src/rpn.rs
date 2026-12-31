use crate::lvc::{SensorTable, SharedVarBank};
use crate::MathError;

#[derive(Debug, Clone, Copy, PartialEq)]
pub enum Op {
    PushConst(f32),
    /// Byte index `0..=77` (`A..Z`, `AA..BZ`)
    LoadByte(u8),
    /// Signed 8-bit (`SIGNED(A)`)
    LoadSignedByte(u8),
    /// Unsigned 16-bit Big-Endian (`(A*256)+B`)
    LoadU16Be(u8),
    /// Signed 16-bit Big-Endian (`ShortSigned(A, B)`)
    LoadShortSigned(u8, u8),
    /// Bitfield extraction compatible with OBDb (`bix` + `len`)
    LoadBits {
        bit_offset: u16,
        bit_len: u8,
        signed: bool,
    },
    /// Cross-reference to another sensor (`PID(ID)`)
    LoadSensor(u16),
    /// Elapsed delta time in seconds
    LoadDt,
    Add,
    Sub,
    Mul,
    Div,
    Neg,
    /// Pops bit index `n` and byte/int value `x`, pushes `(x >> n) & 1`
    GetBit,
    BitAnd,
    Shr,
    Shl,
    CmpEq,
    CmpNe,
    CmpLt,
    CmpLe,
    CmpGt,
    CmpGe,
    /// Pops `cond`; if `cond == 0.0`, advances `pc` forward by `offset` instructions.
    JumpIfFalse(u16),
    /// Unconditionally advances `pc` forward by `offset` instructions.
    Jump(u16),
    /// Sets variable slot `k` to top of stack (leaves value on stack)
    SetVar(u8),
    /// Sets variable slot `k` only if uninitialized (leaves value on stack)
    SetVarOnce(u8),
    /// Pops default value, pushes stored variable `k` or default
    GetVar(u8),
    Min,
    Max,
    Clamp {
        min: f32,
        max: f32,
    },
    Ewma {
        alpha: f32,
        prev_sensor: u16,
    },
}

struct Stack {
    data: [f32; 24],
    len: usize,
}

impl Stack {
    const fn new() -> Self {
        Self {
            data: [0.0; 24],
            len: 0,
        }
    }

    #[inline]
    fn push(&mut self, v: f32) -> Result<(), MathError> {
        if self.len >= self.data.len() {
            return Err(MathError::StackOverflow);
        }
        self.data[self.len] = v;
        self.len += 1;
        Ok(())
    }

    #[inline]
    fn pop(&mut self) -> Result<f32, MathError> {
        if self.len == 0 {
            return Err(MathError::StackUnderflow);
        }
        self.len -= 1;
        Ok(self.data[self.len])
    }

    #[inline]
    fn peek(&self) -> Result<f32, MathError> {
        if self.len == 0 {
            return Err(MathError::StackUnderflow);
        }
        Ok(self.data[self.len - 1])
    }
}

#[inline]
fn extract_bits_be(payload: &[u8], bit_offset: u16, bit_len: u8, signed: bool) -> Result<f32, MathError> {
    if bit_len == 0 || bit_len > 32 {
        return Err(MathError::PayloadOutOfBounds);
    }
    let start = usize::from(bit_offset);
    let end = start + usize::from(bit_len);
    let needed_bytes = end.div_ceil(8);
    if needed_bytes > payload.len() {
        return Err(MathError::PayloadOutOfBounds);
    }

    let mut acc: u64 = 0;
    let first_byte = start / 8;
    let last_byte = (end - 1) / 8;
    for &b in &payload[first_byte..=last_byte] {
        acc = (acc << 8) | u64::from(b);
    }
    let total_bits = (last_byte - first_byte + 1) * 8;
    let right_shift = total_bits - ((end - first_byte * 8));
    let mask = if bit_len == 64 {
        u64::MAX
    } else {
        (1u64 << bit_len) - 1
    };
    let raw = ((acc >> right_shift) & mask) as u32;

    if signed && bit_len < 32 {
        let sign_bit = 1u32 << (bit_len - 1);
        let extended = if (raw & sign_bit) != 0 {
            (raw | !((1u32 << bit_len) - 1)) as i32
        } else {
            raw as i32
        };
        Ok(extended as f32)
    } else if signed {
        Ok((raw as i32) as f32)
    } else {
        Ok(raw as f32)
    }
}

/// Evaluates an RPN bytecode sequence on a fixed stack with zero heap allocations.
pub fn eval_rpn<const N: usize, const VARS: usize>(
    ops: &[Op],
    payload: &[u8],
    lvc: Option<&SensorTable<N>>,
    mut vars: Option<&mut SharedVarBank<VARS>>,
    dt_sec: f32,
) -> Result<f32, MathError> {
    let mut stack = Stack::new();

    let mut pc = 0usize;
    while pc < ops.len() {
        let op = ops[pc];
        pc += 1;
        match op {
            Op::PushConst(c) => stack.push(c)?,
            Op::LoadByte(idx) => {
                let b = *payload
                    .get(usize::from(idx))
                    .ok_or(MathError::PayloadOutOfBounds)?;
                stack.push(f32::from(b))?;
            }
            Op::LoadSignedByte(idx) => {
                let b = *payload
                    .get(usize::from(idx))
                    .ok_or(MathError::PayloadOutOfBounds)? as i8;
                stack.push(f32::from(b))?;
            }
            Op::LoadU16Be(idx) => {
                let i = usize::from(idx);
                let hi = *payload.get(i).ok_or(MathError::PayloadOutOfBounds)?;
                let lo = *payload.get(i + 1).ok_or(MathError::PayloadOutOfBounds)?;
                stack.push(f32::from(u16::from_be_bytes([hi, lo])))?;
            }
            Op::LoadShortSigned(idx_a, idx_b) => {
                let a = *payload
                    .get(usize::from(idx_a))
                    .ok_or(MathError::PayloadOutOfBounds)?;
                let b = *payload
                    .get(usize::from(idx_b))
                    .ok_or(MathError::PayloadOutOfBounds)?;
                stack.push(f32::from(i16::from_be_bytes([a, b])))?;
            }
            Op::LoadBits {
                bit_offset,
                bit_len,
                signed,
            } => {
                let v = extract_bits_be(payload, bit_offset, bit_len, signed)?;
                stack.push(v)?;
            }
            Op::LoadSensor(sensor_id) => {
                let table = lvc.ok_or(MathError::MissingSensorDependency)?;
                let snap = table
                    .read(sensor_id)
                    .ok_or(MathError::MissingSensorDependency)?;
                stack.push(snap.value)?;
            }
            Op::LoadDt => stack.push(dt_sec)?,
            Op::Add => {
                let b = stack.pop()?;
                let a = stack.pop()?;
                stack.push(a + b)?;
            }
            Op::Sub => {
                let b = stack.pop()?;
                let a = stack.pop()?;
                stack.push(a - b)?;
            }
            Op::Mul => {
                let b = stack.pop()?;
                let a = stack.pop()?;
                stack.push(a * b)?;
            }
            Op::Div => {
                let b = stack.pop()?;
                let a = stack.pop()?;
                if b == 0.0 || !b.is_finite() {
                    return Err(MathError::DivisionByZero);
                }
                stack.push(a / b)?;
            }
            Op::Neg => {
                let a = stack.pop()?;
                stack.push(-a)?;
            }
            Op::GetBit => {
                let bit = (stack.pop()? as i32).clamp(0, 31) as u32;
                let val = stack.pop()? as i64;
                stack.push(((val >> bit) & 1) as f32)?;
            }
            Op::BitAnd => {
                let b = stack.pop()? as i64;
                let a = stack.pop()? as i64;
                stack.push((a & b) as f32)?;
            }
            Op::Shr => {
                let b = (stack.pop()? as i32).clamp(0, 31) as u32;
                let a = stack.pop()? as i64;
                stack.push((a >> b) as f32)?;
            }
            Op::Shl => {
                let b = (stack.pop()? as i32).clamp(0, 31) as u32;
                let a = stack.pop()? as i64;
                stack.push((a << b) as f32)?;
            }
            Op::CmpEq => {
                let b = stack.pop()?;
                let a = stack.pop()?;
                stack.push(if (a - b).abs() <= f32::EPSILON { 1.0 } else { 0.0 })?;
            }
            Op::CmpNe => {
                let b = stack.pop()?;
                let a = stack.pop()?;
                stack.push(if (a - b).abs() > f32::EPSILON { 1.0 } else { 0.0 })?;
            }
            Op::CmpLt => {
                let b = stack.pop()?;
                let a = stack.pop()?;
                stack.push(if a < b { 1.0 } else { 0.0 })?;
            }
            Op::CmpLe => {
                let b = stack.pop()?;
                let a = stack.pop()?;
                stack.push(if a <= b { 1.0 } else { 0.0 })?;
            }
            Op::CmpGt => {
                let b = stack.pop()?;
                let a = stack.pop()?;
                stack.push(if a > b { 1.0 } else { 0.0 })?;
            }
            Op::CmpGe => {
                let b = stack.pop()?;
                let a = stack.pop()?;
                stack.push(if a >= b { 1.0 } else { 0.0 })?;
            }
            Op::JumpIfFalse(offset) => {
                let cond = stack.pop()?;
                if cond == 0.0 {
                    pc = pc.saturating_add(usize::from(offset));
                }
            }
            Op::Jump(offset) => {
                pc = pc.saturating_add(usize::from(offset));
            }
            Op::SetVar(slot) => {
                let v = stack.peek()?;
                if let Some(ref mut bank) = vars {
                    bank.set_var(slot, v);
                }
            }
            Op::SetVarOnce(slot) => {
                let v = stack.peek()?;
                if let Some(ref mut bank) = vars {
                    bank.set_var_once(slot, v);
                }
            }
            Op::GetVar(slot) => {
                let default = stack.pop()?;
                let v = match vars {
                    Some(ref bank) => bank.get_var(slot, default),
                    None => default,
                };
                stack.push(v)?;
            }
            Op::Min => {
                let b = stack.pop()?;
                let a = stack.pop()?;
                stack.push(a.min(b))?;
            }
            Op::Max => {
                let b = stack.pop()?;
                let a = stack.pop()?;
                stack.push(a.max(b))?;
            }
            Op::Clamp { min, max } => {
                let a = stack.pop()?;
                stack.push(a.clamp(min, max))?;
            }
            Op::Ewma { alpha, prev_sensor } => {
                let cur = stack.pop()?;
                let blended = match lvc.and_then(|t| t.read(prev_sensor)) {
                    Some(prev) => alpha * cur + (1.0 - alpha) * prev.value,
                    None => cur,
                };
                stack.push(blended)?;
            }
        }
    }

    let res = stack.pop()?;
    if !res.is_finite() {
        return Err(MathError::NonFiniteResult);
    }
    Ok(res)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn protects_against_division_by_zero_and_extracts_bits() {
        let ops = [Op::LoadByte(0), Op::PushConst(0.0), Op::Div];
        assert_eq!(
            eval_rpn::<8, 4>(&ops, &[10], None, None, 0.0),
            Err(MathError::DivisionByZero)
        );

        let bits_ops = [Op::LoadBits {
            bit_offset: 0,
            bit_len: 16,
            signed: false,
        }];
        let rpm_raw = eval_rpn::<8, 4>(&bits_ops, &[0x0C, 0x9C], None, None, 0.0).unwrap();
        assert_eq!(rpm_raw / 4.0, 807.0);
    }
}

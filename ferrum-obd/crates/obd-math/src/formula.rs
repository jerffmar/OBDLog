use crate::rpn::Op;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum FormulaCompileError {
    UnexpectedToken,
    UnexpectedEnd,
    UnknownFunction,
    UnknownIdentifier,
    InvalidArgCount,
    InvalidVarSlot,
    OutputBufferFull,
}

/// Maps Car Scanner case-sensitive byte identifiers (`A..Z`, `AA..BZ`) to payload indices `0..77`.
pub fn parse_byte_var(ident: &str) -> Option<u8> {
    let b = ident.as_bytes();
    match b.len() {
        1 if b[0].is_ascii_uppercase() => Some(b[0] - b'A'),
        2 if matches!(b[0], b'A' | b'B') && b[1].is_ascii_uppercase() => {
            let base = if b[0] == b'A' { 26 } else { 52 };
            Some(base + (b[1] - b'A'))
        }
        _ => None,
    }
}

#[derive(Debug, Clone, Copy, PartialEq)]
enum Tok<'a> {
    Num(f32),
    Ident(&'a str),
    LParen,
    RParen,
    Comma,
    Semi,
    Plus,
    Minus,
    Star,
    Slash,
    Eq,
    Ne,
    Lt,
    Le,
    Gt,
    Ge,
}

struct Lexer<'a> {
    src: &'a [u8],
    pos: usize,
}

impl<'a> Lexer<'a> {
    fn new(s: &'a str) -> Self {
        Self {
            src: s.as_bytes(),
            pos: 0,
        }
    }

    fn skip_ws(&mut self) {
        while self.pos < self.src.len() && self.src[self.pos].is_ascii_whitespace() {
            self.pos += 1;
        }
    }

    fn next_tok(&mut self) -> Result<Option<Tok<'a>>, FormulaCompileError> {
        self.skip_ws();
        if self.pos >= self.src.len() {
            return Ok(None);
        }
        let c = self.src[self.pos];
        let tok = match c {
            b'(' => {
                self.pos += 1;
                Tok::LParen
            }
            b')' => {
                self.pos += 1;
                Tok::RParen
            }
            b',' => {
                self.pos += 1;
                Tok::Comma
            }
            b';' => {
                self.pos += 1;
                Tok::Semi
            }
            b'+' => {
                self.pos += 1;
                Tok::Plus
            }
            b'-' => {
                self.pos += 1;
                Tok::Minus
            }
            b'*' => {
                self.pos += 1;
                Tok::Star
            }
            b'/' => {
                self.pos += 1;
                Tok::Slash
            }
            b'=' if self.src.get(self.pos + 1) == Some(&b'=') => {
                self.pos += 2;
                Tok::Eq
            }
            b'!' if self.src.get(self.pos + 1) == Some(&b'=') => {
                self.pos += 2;
                Tok::Ne
            }
            b'<' if self.src.get(self.pos + 1) == Some(&b'=') => {
                self.pos += 2;
                Tok::Le
            }
            b'<' => {
                self.pos += 1;
                Tok::Lt
            }
            b'>' if self.src.get(self.pos + 1) == Some(&b'=') => {
                self.pos += 2;
                Tok::Ge
            }
            b'>' => {
                self.pos += 1;
                Tok::Gt
            }
            b'0'..=b'9' | b'.' => {
                let start = self.pos;
                if c == b'0' && matches!(self.src.get(self.pos + 1), Some(b'x' | b'X')) {
                    self.pos += 2;
                    let hex_start = self.pos;
                    while self.pos < self.src.len() && self.src[self.pos].is_ascii_hexdigit() {
                        self.pos += 1;
                    }
                    let hex_str = core::str::from_utf8(&self.src[hex_start..self.pos])
                        .map_err(|_| FormulaCompileError::UnexpectedToken)?;
                    let val = u32::from_str_radix(hex_str, 16)
                        .map_err(|_| FormulaCompileError::UnexpectedToken)?;
                    return Ok(Some(Tok::Num(val as f32)));
                }
                while self.pos < self.src.len()
                    && (self.src[self.pos].is_ascii_digit() || self.src[self.pos] == b'.')
                {
                    self.pos += 1;
                }
                let num_str = core::str::from_utf8(&self.src[start..self.pos])
                    .map_err(|_| FormulaCompileError::UnexpectedToken)?;
                let val = num_str
                    .parse::<f32>()
                    .map_err(|_| FormulaCompileError::UnexpectedToken)?;
                Tok::Num(val)
            }
            b'A'..=b'Z' | b'a'..=b'z' | b'_' => {
                let start = self.pos;
                while self.pos < self.src.len()
                    && (self.src[self.pos].is_ascii_alphanumeric() || self.src[self.pos] == b'_')
                {
                    self.pos += 1;
                }
                let ident = core::str::from_utf8(&self.src[start..self.pos])
                    .map_err(|_| FormulaCompileError::UnexpectedToken)?;
                Tok::Ident(ident)
            }
            _ => return Err(FormulaCompileError::UnexpectedToken),
        };
        Ok(Some(tok))
    }
}

struct Compiler<'a, 'b> {
    lexer: Lexer<'a>,
    cur: Option<Tok<'a>>,
    out: &'b mut [Op],
    len: usize,
}

impl<'a, 'b> Compiler<'a, 'b> {
    fn new(expr: &'a str, out: &'b mut [Op]) -> Result<Self, FormulaCompileError> {
        let mut lexer = Lexer::new(expr);
        let cur = lexer.next_tok()?;
        Ok(Self {
            lexer,
            cur,
            out,
            len: 0,
        })
    }

    fn bump(&mut self) -> Result<(), FormulaCompileError> {
        self.cur = self.lexer.next_tok()?;
        Ok(())
    }

    fn emit(&mut self, op: Op) -> Result<(), FormulaCompileError> {
        if self.len >= self.out.len() {
            return Err(FormulaCompileError::OutputBufferFull);
        }
        self.out[self.len] = op;
        self.len += 1;
        Ok(())
    }

    fn expect(&mut self, expected: Tok<'_>) -> Result<(), FormulaCompileError> {
        if self.cur == Some(expected) {
            self.bump()
        } else {
            Err(FormulaCompileError::UnexpectedToken)
        }
    }

    fn parse_comparison(&mut self) -> Result<(), FormulaCompileError> {
        self.parse_add_sub()?;
        loop {
            let op = match self.cur {
                Some(Tok::Eq) => Op::CmpEq,
                Some(Tok::Ne) => Op::CmpNe,
                Some(Tok::Lt) => Op::CmpLt,
                Some(Tok::Le) => Op::CmpLe,
                Some(Tok::Gt) => Op::CmpGt,
                Some(Tok::Ge) => Op::CmpGe,
                _ => break,
            };
            self.bump()?;
            self.parse_add_sub()?;
            self.emit(op)?;
        }
        Ok(())
    }

    fn parse_add_sub(&mut self) -> Result<(), FormulaCompileError> {
        self.parse_mul_div()?;
        loop {
            let op = match self.cur {
                Some(Tok::Plus) => Op::Add,
                Some(Tok::Minus) => Op::Sub,
                _ => break,
            };
            self.bump()?;
            self.parse_mul_div()?;
            self.emit(op)?;
        }
        Ok(())
    }

    fn parse_mul_div(&mut self) -> Result<(), FormulaCompileError> {
        self.parse_unary()?;
        loop {
            let op = match self.cur {
                Some(Tok::Star) => Op::Mul,
                Some(Tok::Slash) => Op::Div,
                _ => break,
            };
            self.bump()?;
            self.parse_unary()?;
            self.emit(op)?;
        }
        Ok(())
    }

    fn parse_unary(&mut self) -> Result<(), FormulaCompileError> {
        if self.cur == Some(Tok::Minus) {
            self.bump()?;
            self.parse_unary()?;
            self.emit(Op::Neg)
        } else {
            self.parse_primary()
        }
    }

    fn parse_ident_arg(&mut self) -> Result<u8, FormulaCompileError> {
        match self.cur {
            Some(Tok::Ident(id)) => {
                let idx = parse_byte_var(id).ok_or(FormulaCompileError::UnknownIdentifier)?;
                self.bump()?;
                Ok(idx)
            }
            _ => Err(FormulaCompileError::UnexpectedToken),
        }
    }

    fn parse_const_u16(&mut self) -> Result<u16, FormulaCompileError> {
        match self.cur {
            Some(Tok::Num(n)) if n >= 0.0 && n <= f32::from(u16::MAX) => {
                self.bump()?;
                Ok(n as u16)
            }
            _ => Err(FormulaCompileError::InvalidVarSlot),
        }
    }

    fn parse_primary(&mut self) -> Result<(), FormulaCompileError> {
        match self.cur {
            Some(Tok::Num(v)) => {
                self.bump()?;
                self.emit(Op::PushConst(v))
            }
            Some(Tok::LParen) => {
                self.bump()?;
                self.parse_comparison()?;
                self.expect(Tok::RParen)
            }
            Some(Tok::Ident(name)) => {
                self.bump()?;
                if self.cur == Some(Tok::LParen) {
                    self.bump()?; // consume '('
                    self.compile_call(name)
                } else {
                    let idx = parse_byte_var(name).ok_or(FormulaCompileError::UnknownIdentifier)?;
                    self.emit(Op::LoadByte(idx))
                }
            }
            None => Err(FormulaCompileError::UnexpectedEnd),
            _ => Err(FormulaCompileError::UnexpectedToken),
        }
    }

    fn compile_call(&mut self, name: &str) -> Result<(), FormulaCompileError> {
        if name.eq_ignore_ascii_case("SIGNED") {
            let idx = self.parse_ident_arg()?;
            self.expect(Tok::RParen)?;
            self.emit(Op::LoadSignedByte(idx))
        } else if name.eq_ignore_ascii_case("ShortSigned") {
            let a = self.parse_ident_arg()?;
            self.expect(Tok::Comma)?;
            let b = self.parse_ident_arg()?;
            self.expect(Tok::RParen)?;
            self.emit(Op::LoadShortSigned(a, b))
        } else if name.eq_ignore_ascii_case("GetBit") {
            self.parse_comparison()?;
            self.expect(Tok::Comma)?;
            self.parse_comparison()?;
            self.expect(Tok::RParen)?;
            self.emit(Op::GetBit)
        } else if name.eq_ignore_ascii_case("And") {
            self.parse_comparison()?;
            self.expect(Tok::Comma)?;
            self.parse_comparison()?;
            self.expect(Tok::RParen)?;
            self.emit(Op::BitAnd)
        } else if name.eq_ignore_ascii_case("Shr") {
            self.parse_comparison()?;
            self.expect(Tok::Comma)?;
            self.parse_comparison()?;
            self.expect(Tok::RParen)?;
            self.emit(Op::Shr)
        } else if name.eq_ignore_ascii_case("Shl") {
            self.parse_comparison()?;
            self.expect(Tok::Comma)?;
            self.parse_comparison()?;
            self.expect(Tok::RParen)?;
            self.emit(Op::Shl)
        } else if name.eq_ignore_ascii_case("if") {
            self.parse_comparison()?;
            self.expect(Tok::Semi)?;
            let jfalse_idx = self.len;
            self.emit(Op::JumpIfFalse(0))?;
            self.parse_comparison()?;
            self.expect(Tok::Semi)?;
            let jmp_end_idx = self.len;
            self.emit(Op::Jump(0))?;
            let false_rel = (self.len - (jfalse_idx + 1)) as u16;
            self.out[jfalse_idx] = Op::JumpIfFalse(false_rel);
            self.parse_comparison()?;
            self.expect(Tok::RParen)?;
            let end_rel = (self.len - (jmp_end_idx + 1)) as u16;
            self.out[jmp_end_idx] = Op::Jump(end_rel);
            Ok(())
        } else if name.eq_ignore_ascii_case("SetVar") {
            let slot = self.parse_const_u16()?;
            let slot_u8 = u8::try_from(slot).map_err(|_| FormulaCompileError::InvalidVarSlot)?;
            self.expect(Tok::Comma)?;
            self.parse_comparison()?;
            self.expect(Tok::RParen)?;
            self.emit(Op::SetVar(slot_u8))
        } else if name.eq_ignore_ascii_case("SetVarOnce") {
            let slot = self.parse_const_u16()?;
            let slot_u8 = u8::try_from(slot).map_err(|_| FormulaCompileError::InvalidVarSlot)?;
            self.expect(Tok::Comma)?;
            self.parse_comparison()?;
            self.expect(Tok::RParen)?;
            self.emit(Op::SetVarOnce(slot_u8))
        } else if name.eq_ignore_ascii_case("GetVar") {
            let slot = self.parse_const_u16()?;
            let slot_u8 = u8::try_from(slot).map_err(|_| FormulaCompileError::InvalidVarSlot)?;
            self.expect(Tok::Comma)?;
            self.parse_comparison()?;
            self.expect(Tok::RParen)?;
            self.emit(Op::GetVar(slot_u8))
        } else if name.eq_ignore_ascii_case("PID") {
            let id = self.parse_const_u16()?;
            self.expect(Tok::RParen)?;
            self.emit(Op::LoadSensor(id))
        } else {
            Err(FormulaCompileError::UnknownFunction)
        }
    }
}

/// Compiles a Car Scanner formula expression (Whitepaper §5.2) into RPN ops without heap allocations.
pub fn compile_carscanner_formula(
    expr: &str,
    out_ops: &mut [Op],
) -> Result<usize, FormulaCompileError> {
    let mut c = Compiler::new(expr, out_ops)?;
    c.parse_comparison()?;
    if c.cur.is_some() {
        return Err(FormulaCompileError::UnexpectedToken);
    }
    Ok(c.len)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::lvc::{SensorTable, SharedVarBank, FLAG_VALID};
    use crate::rpn::eval_rpn;

    #[test]
    fn compiles_and_evaluates_carscanner_formulas() {
        let mut ops = [Op::PushConst(0.0); 32];

        // RPM example from Whitepaper §5.1
        let n = compile_carscanner_formula("(A * 256 + B) / 4", &mut ops).unwrap();
        let rpm = eval_rpn::<8, 4>(&ops[..n], &[0x0C, 0x9C], None, None, 0.0).unwrap();
        assert_eq!(rpm, 807.0);

        // ShortSigned + SetVar + GetBit + if()
        let n2 = compile_carscanner_formula(
            "if(GetBit(A, 3) == 1; SetVar(0, B * 1.5); GetVar(0, 10.0))",
            &mut ops,
        )
        .unwrap();
        let mut bank = SharedVarBank::<8>::new();
        // Bit 3 of 0x08 is 1 -> sets var 0 = 4 * 1.5 = 6.0
        let v1 = eval_rpn::<8, 8>(&ops[..n2], &[0x08, 4], None, Some(&mut bank), 0.0).unwrap();
        assert_eq!(v1, 6.0);
        // Bit 3 of 0x00 is 0 -> returns GetVar(0, 10.0) == 6.0
        let v2 = eval_rpn::<8, 8>(&ops[..n2], &[0x00, 99], None, Some(&mut bank), 0.0).unwrap();
        assert_eq!(v2, 6.0);

        // Cross-reference PID(12) + ShortSigned(A,B)
        let lvc = SensorTable::<32>::new();
        lvc.write(12, 2000.0, 100, FLAG_VALID);
        let n3 = compile_carscanner_formula("ShortSigned(A, B) * 0.01 + PID(12)", &mut ops).unwrap();
        // 0xFF9C = -100 -> -1.0 + 2000.0 = 1999.0
        let v3 = eval_rpn(&ops[..n3], &[0xFF, 0x9C], Some(&lvc), Some(&mut bank), 0.0).unwrap();
        assert!((v3 - 1999.0).abs() < 0.001);
    }

    #[test]
    fn maps_extended_byte_variables_case_sensitively() {
        assert_eq!(parse_byte_var("A"), Some(0));
        assert_eq!(parse_byte_var("Z"), Some(25));
        assert_eq!(parse_byte_var("AA"), Some(26));
        assert_eq!(parse_byte_var("AZ"), Some(51));
        assert_eq!(parse_byte_var("BA"), Some(52));
        assert_eq!(parse_byte_var("BZ"), Some(77));
        assert_eq!(parse_byte_var("a"), None);
    }
}

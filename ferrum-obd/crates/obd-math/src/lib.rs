//! Zero-allocation RPN math VM, lock-free Last Value Cache (SeqLock),
//! Car Scanner formula compiler (`A..BZ`, `SIGNED`, `ShortSigned`, `GetBit`, `if`, `SetVar`),
//! ICE/Flex virtual sensors, 0–100 km/h timer, and EV BMS cell-imbalance forensics.

#![forbid(unsafe_code)]

pub mod catalyst_diag;
pub mod formula;
pub mod lvc;
pub mod rpn;
pub mod virtual_sensors;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MathError {
    StackUnderflow,
    StackOverflow,
    PayloadOutOfBounds,
    DivisionByZero,
    NonFiniteResult,
    MissingSensorDependency,
}

impl core::fmt::Display for MathError {
    fn fmt(&self, f: &mut core::fmt::Formatter<'_>) -> core::fmt::Result {
        match self {
            Self::StackUnderflow => f.write_str("RPN stack underflow"),
            Self::StackOverflow => f.write_str("RPN stack overflow"),
            Self::PayloadOutOfBounds => f.write_str("OBD payload byte/bit out of bounds"),
            Self::DivisionByZero => f.write_str("division by zero"),
            Self::NonFiniteResult => f.write_str("non-finite NaN/Inf math result"),
            Self::MissingSensorDependency => f.write_str("missing sensor dependency in LVC"),
        }
    }
}

impl std::error::Error for MathError {}

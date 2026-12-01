#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
#[repr(u8)]
pub enum PollTier {
    Critical = 0, // 10–25 Hz: RPM, MAP/MAF, TPS, Speed
    Fast = 1,     // 2–5 Hz: Timing, STFT, Rail Pressure, Virtual Fuel
    Slow = 2,     // 0.2–0.5 Hz: ECT, IAT, LTFT, Battery, Fuel Level
    OnDemand = 3, // DTCs, Freeze Frame, Mode 06
}

#[derive(Debug, Clone, Copy)]
pub struct ScheduledCommand {
    pub id: u16,
    pub tx_header: u32,
    pub rx_filter: Option<u32>,
    pub pdu: [u8; 8],
    pub pdu_len: u8,
    pub expected_frames: Option<u8>,
    pub tier: PollTier,
    pub interval_ms: u32,
    pub next_due_ms: u64,
    pub fail_streak: u8,
    pub active_for_display: bool,
    pub disabled: bool,
}

impl ScheduledCommand {
    pub const fn empty() -> Self {
        Self {
            id: 0,
            tx_header: 0x7DF,
            rx_filter: None,
            pdu: [0u8; 8],
            pdu_len: 0,
            expected_frames: None,
            tier: PollTier::Fast,
            interval_ms: 250,
            next_due_ms: 0,
            fail_streak: 0,
            active_for_display: true,
            disabled: false,
        }
    }
}

/// Fixed-capacity header-aware WDRR scheduler with display-driven dependency gating and auto-demotion.
pub struct HeaderAwareScheduler<const MAX_CMDS: usize> {
    cmds: [ScheduledCommand; MAX_CMDS],
    len: usize,
}

impl<const MAX_CMDS: usize> Default for HeaderAwareScheduler<MAX_CMDS> {
    fn default() -> Self {
        Self::new()
    }
}

impl<const MAX_CMDS: usize> HeaderAwareScheduler<MAX_CMDS> {
    pub const fn new() -> Self {
        Self {
            cmds: [ScheduledCommand::empty(); MAX_CMDS],
            len: 0,
        }
    }

    pub fn push(&mut self, cmd: ScheduledCommand) -> bool {
        if self.len >= MAX_CMDS {
            return false;
        }
        self.cmds[self.len] = cmd;
        self.len += 1;
        true
    }

    pub fn len(&self) -> usize {
        self.len
    }

    pub fn is_empty(&self) -> bool {
        self.len == 0
    }

    /// Whitepaper §4.3: marks a displayed command AND its virtual-sensor dependencies active on the CAN bus.
    pub fn enable_command_with_deps(&mut self, cmd_id: u16, dep_cmd_ids: &[u16]) {
        for c in &mut self.cmds[..self.len] {
            if c.id == cmd_id || dep_cmd_ids.contains(&c.id) {
                c.active_for_display = true;
            }
        }
    }

    pub fn set_display_mask(&mut self, active_ids: &[u16]) {
        for c in &mut self.cmds[..self.len] {
            c.active_for_display = active_ids.contains(&c.id);
        }
    }

    /// Picks the next due command, preferring the current `tx_header` if a command on that ECU is due
    /// within a 5 ms coalescing window to avoid `ATSH` header switching overhead.
    pub fn next_due(&self, now_ms: u64, current_tx_header: Option<u32>) -> Option<usize> {
        let mut best_same_hdr: Option<(usize, PollTier, u64)> = None;
        let mut best_any: Option<(usize, PollTier, u64)> = None;

        for (idx, c) in self.cmds[..self.len].iter().enumerate() {
            if c.disabled || !c.active_for_display {
                continue;
            }
            if c.next_due_ms > now_ms + 5 {
                continue;
            }
            let due = c.next_due_ms <= now_ms;
            if let Some(hdr) = current_tx_header {
                if c.tx_header == hdr {
                    let replace = match best_same_hdr {
                        None => true,
                        Some((_, bt, bd)) => (c.tier, c.next_due_ms) < (bt, bd),
                    };
                    if replace {
                        best_same_hdr = Some((idx, c.tier, c.next_due_ms));
                    }
                }
            }
            if due {
                let replace = match best_any {
                    None => true,
                    Some((_, bt, bd)) => (c.tier, c.next_due_ms) < (bt, bd),
                };
                if replace {
                    best_any = Some((idx, c.tier, c.next_due_ms));
                }
            }
        }

        if let (Some((s_idx, s_tier, _)), Some((_, a_tier, _))) = (best_same_hdr, best_any) {
            if s_tier <= a_tier {
                return Some(s_idx);
            }
        } else if let Some((s_idx, _, _)) = best_same_hdr {
            return Some(s_idx);
        }
        best_any.map(|(i, _, _)| i)
    }

    pub fn get(&self, idx: usize) -> &ScheduledCommand {
        &self.cmds[idx]
    }

    pub fn mark_success(&mut self, idx: usize, now_ms: u64) {
        let c = &mut self.cmds[idx];
        c.fail_streak = 0;
        c.next_due_ms = now_ms + u64::from(c.interval_ms);
    }

    /// Auto-demotes dead PIDs after 3 consecutive `NO DATA` or `NRC 0x31` responses.
    pub fn mark_failure(&mut self, idx: usize, now_ms: u64, permanent_unsupported: bool) {
        let c = &mut self.cmds[idx];
        c.fail_streak = c.fail_streak.saturating_add(1);
        c.next_due_ms = now_ms + u64::from(c.interval_ms);
        if permanent_unsupported && c.fail_streak >= 3 {
            c.disabled = true;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn coalesces_same_header_and_demotes_dead_pid() {
        let mut sched = HeaderAwareScheduler::<8>::new();
        sched.push(ScheduledCommand {
            id: 1,
            tx_header: 0x7E1,
            pdu: [0x22, 0x10, 0x01, 0, 0, 0, 0, 0],
            pdu_len: 3,
            tier: PollTier::Critical,
            interval_ms: 50,
            next_due_ms: 100,
            ..ScheduledCommand::empty()
        });
        sched.push(ScheduledCommand {
            id: 2,
            tx_header: 0x7E0,
            pdu: [0x01, 0x0C, 0, 0, 0, 0, 0, 0],
            pdu_len: 2,
            tier: PollTier::Critical,
            interval_ms: 50,
            next_due_ms: 102,
            ..ScheduledCommand::empty()
        });

        // Current header 0x7E0 coalesces command 2 within 5ms window
        assert_eq!(sched.next_due(100, Some(0x7E0)), Some(1));

        for t in [100, 150, 200] {
            sched.mark_failure(0, t, true);
        }
        assert!(sched.get(0).disabled);
    }
}

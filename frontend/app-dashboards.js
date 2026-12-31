/* AutoMetrics / FerrumOBD — Web Dashboard renderer matching Android App pages + Studio sync */
(() => {
    const STORAGE_TAB_KEY = 'autometrics_app_dash_tab';
    const STORAGE_ECON_KEY = 'autometrics_app_dash_econ';

    const ACCENTS = {
        CYAN: '#29d3e8',
        AMBER: '#f6b93b',
        PINK: '#f472b6',
        GREEN: '#3dd68c',
        BLUE: '#38bdf8',
        VIOLET: '#a688fa',
        RED: '#f25f5c',
    };

    const BUILTIN_PAGES = [
        {
            id: 'conducao',
            title: 'Condução',
            kind: '3x2',
            slots: [
                { metric: 'RPM', label: 'RPM', style: 'GAUGE_ARC', accent: 'CYAN', min: 0, max: 7000, unit: 'rpm', dec: 0 },
                { metric: 'SPEED', label: 'Velocidade', style: 'GAUGE_ARC', accent: 'AMBER', min: 0, max: 200, unit: 'km/h', dec: 0 },
                { metric: 'COOLANT', label: 'Água', style: 'GAUGE_ARC', accent: 'GREEN', min: 40, max: 120, unit: '°C', dec: 0 },
                { metric: 'INSTANT_FUEL', label: 'Consumo Inst.', style: 'DIGITAL_BIG', accent: 'CYAN', min: 0, max: 30, unit: 'km/L', dec: 1 },
                { metric: 'BATTERY', label: 'Bateria', style: 'DIGITAL_BIG', accent: 'AMBER', min: 10, max: 16, unit: 'V', dec: 2 },
                { metric: 'TPS', label: 'Borboleta (TPS)', style: 'BAR_LINEAR', accent: 'VIOLET', min: 0, max: 100, unit: '%', dec: 0 },
            ],
        },
        {
            id: 'consumo',
            title: 'Consumo',
            kind: '3x2',
            slots: [
                { metric: 'INSTANT_FUEL', label: 'Consumo Inst.', style: 'GAUGE_ARC', accent: 'CYAN', min: 0, max: 30, unit: 'km/L', dec: 1 },
                { metric: 'AVG_FUEL', label: 'Consumo Médio', style: 'DIGITAL_BIG', accent: 'GREEN', min: 0, max: 30, unit: 'km/L', dec: 1 },
                { metric: 'FUEL_RATE_LPH', label: 'Vazão Comb.', style: 'DIGITAL_BIG', accent: 'AMBER', min: 0, max: 20, unit: 'L/h', dec: 2 },
                { metric: 'ETHANOL', label: 'Etanol Est.', style: 'BAR_LINEAR', accent: 'GREEN', min: 0, max: 100, unit: '%', dec: 0 },
                { metric: 'TRIP_DIST', label: 'Distância', style: 'DIGITAL_BIG', accent: 'BLUE', min: 0, max: 500, unit: 'km', dec: 1 },
                { metric: 'ENGINE_TIME', label: 'Tempo Motor', style: 'DIGITAL_BIG', accent: 'VIOLET', min: 0, max: 3600, unit: '', dec: 0 },
            ],
        },
        {
            id: 'motor',
            title: 'Motor',
            kind: '3x2',
            slots: [
                { metric: 'MAP', label: 'MAP', style: 'GAUGE_ARC', accent: 'PINK', min: 0, max: 120, unit: 'kPa', dec: 0 },
                { metric: 'IAT', label: 'Temp. Admissão', style: 'DIGITAL_BIG', accent: 'BLUE', min: 0, max: 80, unit: '°C', dec: 0 },
                { metric: 'TIMING_ADV', label: 'Avanço Ign.', style: 'DIGITAL_BIG', accent: 'PINK', min: -10, max: 45, unit: '°', dec: 1 },
                { metric: 'STFT', label: 'STFT Curto', style: 'BAR_LINEAR', accent: 'CYAN', min: -25, max: 25, unit: '%', dec: 1 },
                { metric: 'LTFT', label: 'LTFT Longo', style: 'BAR_LINEAR', accent: 'GREEN', min: -25, max: 25, unit: '%', dec: 1 },
                { metric: 'COOLANT', label: 'Água', style: 'DIGITAL_BIG', accent: 'GREEN', min: 40, max: 120, unit: '°C', dec: 0 },
            ],
        },
        { id: 'corrida', title: 'Corrida', kind: 'corrida' },
    ];

    let activeTabId = localStorage.getItem(STORAGE_TAB_KEY) || 'conducao';
    let studioPages = [];
    let latestTelemetry = {};
    let sparkHistory = {};
    let lastSampleTs = null;
    let econState = loadEconomyState();

    function operationalDayKey(now = new Date()) {
        const d = new Date(now.getTime() - 4 * 3600 * 1000);
        return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
    }

    function loadEconomyState() {
        const dayKey = operationalDayKey();
        try {
            const raw = JSON.parse(localStorage.getItem(STORAGE_ECON_KEY) || 'null');
            if (raw && raw.dayKey === dayKey) {
                return {
                    dayKey,
                    revenueBrl: Number(raw.revenueBrl) || 0,
                    fuelPricePerL: Number(raw.fuelPricePerL) || 5.99,
                    dayDistKm: Number(raw.dayDistKm) || 0,
                    dayFuelUsedL: Number(raw.dayFuelUsedL) || 0,
                    dayDriveTimeSec: Number(raw.dayDriveTimeSec) || 0,
                    weekDistKm: Number(raw.weekDistKm) || Number(raw.dayDistKm) || 0,
                    weekFuelUsedL: Number(raw.weekFuelUsedL) || Number(raw.dayFuelUsedL) || 0,
                };
            }
        } catch {}
        return {
            dayKey,
            revenueBrl: 0,
            fuelPricePerL: 5.99,
            dayDistKm: 0,
            dayFuelUsedL: 0,
            dayDriveTimeSec: 0,
            weekDistKm: 0,
            weekFuelUsedL: 0,
        };
    }

    function saveEconomyState() {
        try { localStorage.setItem(STORAGE_ECON_KEY, JSON.stringify(econState)); } catch {}
    }

    function formatDriveTime(totalSec) {
        const s = Math.max(0, Math.floor(totalSec || 0));
        const h = Math.floor(s / 3600);
        const m = Math.floor((s % 3600) / 60);
        const sec = s % 60;
        if (h > 0) return `${h}:${String(m).padStart(2, '0')}:${String(sec).padStart(2, '0')}`;
        return `${String(m).padStart(2, '0')}:${String(sec).padStart(2, '0')}`;
    }

    function lerpColor(hexA, hexB, t) {
        const c = Math.max(0, Math.min(1, t));
        const a = parseInt(hexA.slice(1), 16);
        const b = parseInt(hexB.slice(1), 16);
        const r = Math.round(((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * c);
        const g = Math.round(((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * c);
        const bl = Math.round((a & 255) + ((b & 255) - (a & 255)) * c);
        return `rgb(${r},${g},${bl})`;
    }

    // Matches DriverEconomyCalc.coolantColorRgb in Android app
    function coolantColorCss(tempC) {
        if (!Number.isFinite(tempC)) return '#8490a3';
        if (tempC <= 80) return lerpColor('#3b82f6', '#3dd68c', tempC / 80);
        if (tempC <= 95) return lerpColor('#3dd68c', '#fb923c', (tempC - 80) / 15);
        return lerpColor('#fb923c', '#f25f5c', (tempC - 95) / 25);
    }

    function rawNum(d, keys) {
        if (!d || !d.raw_pids || typeof d.raw_pids !== 'object') return NaN;
        const lower = {};
        for (const [k, v] of Object.entries(d.raw_pids)) lower[k.toLowerCase()] = v;
        for (const k of keys) {
            const val = lower[k.toLowerCase()];
            if (val !== undefined && val !== null && val !== '') {
                const n = Number(val);
                if (Number.isFinite(n)) return n;
            }
        }
        return NaN;
    }

    function extractMetrics(d) {
        const rpm = d.rpm != null ? Number(d.rpm) : NaN;
        const speed = d.speed != null ? Number(d.speed) : NaN;
        const coolant = d.coolant_temp != null ? Number(d.coolant_temp) : NaN;
        const iat = d.intake_temp != null ? Number(d.intake_temp) : NaN;
        const ambient = d.ambient_temp != null ? Number(d.ambient_temp) : NaN;
        const volt = d.voltage != null ? Number(d.voltage) : NaN;
        const fuelLvl = d.fuel_level != null ? Number(d.fuel_level) : NaN;
        const fuelRate = d.fuel_rate != null ? Number(d.fuel_rate) : NaN;
        const load = d.engine_load != null ? Number(d.engine_load) : NaN;
        const tps = d.throttle_pos != null ? Number(d.throttle_pos) : NaN;
        const map = rawNum(d, ['kb', 'k0b', 'map', 'pid_010b']);
        const stft = rawNum(d, ['k6', 'k06', 'stft', 'pid_0106']);
        const ltft = rawNum(d, ['k7', 'k07', 'ltft', 'pid_0107']);
        const timing = rawNum(d, ['ke', 'k0e', 'timing', 'pid_010e']);
        const ethanol = rawNum(d, ['k22eth', 'k52', 'ethanol', 'pid_0152']);
        const o2s1 = rawNum(d, ['k14', 'o2_b1s1', 'pid_0114']);
        const o2s2 = rawNum(d, ['k15', 'o2_b1s2', 'pid_0115']);
        const instKml = (Number.isFinite(speed) && Number.isFinite(fuelRate) && fuelRate > 0.05)
            ? Math.min(35, speed / fuelRate)
            : rawNum(d, ['kml']);
        const avgKml = econState.dayFuelUsedL > 0.001
            ? Math.min(35, econState.dayDistKm / econState.dayFuelUsedL)
            : (Number.isFinite(instKml) ? instKml : NaN);

        return {
            RPM: rpm,
            SPEED: speed,
            COOLANT: coolant,
            IAT: iat,
            AMBIENT: ambient,
            BATTERY: volt,
            FUEL_LEVEL: fuelLvl,
            FUEL_RATE_LPH: fuelRate,
            LOAD: load,
            TPS: tps,
            MAP: map,
            STFT: stft,
            LTFT: ltft,
            TIMING_ADV: timing,
            ETHANOL: ethanol,
            O2_B1S1: o2s1,
            O2_B1S2: o2s2,
            INSTANT_FUEL: instKml,
            AVG_FUEL: avgKml,
            TRIP_DIST: econState.dayDistKm,
            ENGINE_TIME: econState.dayDriveTimeSec,
            // Studio PID aliases
            PID_010C: rpm,
            PID_010D: speed,
            PID_0105: coolant,
            PID_010F: iat,
            PID_0146: ambient,
            PID_0142: volt,
            PID_012F: fuelLvl,
            PID_FUEL_LPH: fuelRate,
            PID_0104: load,
            PID_0111: tps,
            PID_010B: map,
            PID_0106: stft,
            PID_0107: ltft,
            PID_010E: timing,
            PID_0152: ethanol,
            PID_0114: o2s1,
            PID_0115: o2s2,
            PID_INSTANT_KML: instKml,
            PID_AVG_KML: avgKml,
            PID_TRIP_DIST: econState.dayDistKm,
            PID_ENGINE_TIME: econState.dayDriveTimeSec,
        };
    }

    function evalFormulaSafe(expr, values) {
        try {
            const safe = String(expr || '')
                .replace(/\bmin\s*\(/gi, 'Math.min(')
                .replace(/\bmax\s*\(/gi, 'Math.max(')
                .replace(/\babs\s*\(/gi, 'Math.abs(')
                .replace(/\bround\s*\(/gi, 'Math.round(')
                .replace(/\bsqrt\s*\(/gi, 'Math.sqrt(')
                .replace(/\bclamp\s*\(([^,]+),([^,]+),([^)]+)\)/gi, 'Math.min(Math.max($1,$2),$3)')
                .replace(/\bif\s*\(([^,]+),([^,]+),([^)]+)\)/gi, '(($1)?($2):($3))')
                .replace(/\b(PID_[A-Z0-9_]+|CALC_[A-Z0-9_]+)\b/g, (m) => {
                    const v = values[m];
                    return Number.isFinite(v) ? v : 'NaN';
                });
            if (/[^0-9+\-*/().,?:<>=!\sMathminaxbsroundqrtNaN]/.test(safe)) return NaN;
            return Number(Function('"use strict";return (' + safe + ')')());
        } catch { return NaN; }
    }

    function gaugeSvg(progress, accent, valueText, unit, valSize = 26, unitSize = 11, strokeW = 9, scalePct = 90) {
        const p = Math.max(0, Math.min(1, Number.isFinite(progress) ? progress : 0));
        const r = 42, circ = 2 * Math.PI * r, arc = circ * 0.75, off = arc * (1 - p);
        const valCol = valueText === 'N/A' ? ACCENTS.RED : '#f1f5f9';
        return `
            <svg viewBox="0 0 110 100" style="width:${scalePct}%;max-height:${scalePct}%;">
                <circle cx="55" cy="55" r="${r}" fill="none" stroke="#273040" stroke-width="${strokeW}" stroke-linecap="round"
                    stroke-dasharray="${arc} ${circ}" transform="rotate(135 55 55)"/>
                <circle cx="55" cy="55" r="${r}" fill="none" stroke="${accent}" stroke-width="${strokeW}" stroke-linecap="round"
                    stroke-dasharray="${arc} ${circ}" stroke-dashoffset="${off}" transform="rotate(135 55 55)"/>
                <text x="55" y="59" text-anchor="middle" fill="${valCol}" style="font-family:'JetBrains Mono',monospace;font-weight:700;font-size:${valSize}px;">${valueText}</text>
                ${unit ? `<text x="55" y="75" text-anchor="middle" fill="${accent}" style="font-size:${unitSize}px;font-weight:700;">${unit}</text>` : ''}
            </svg>`;
    }

    function allPages() {
        return [
            ...BUILTIN_PAGES,
            ...studioPages.map(sp => ({ id: 'studio:' + sp.id, title: sp.name || 'Studio', kind: 'studio', spec: sp })),
        ];
    }

    function renderTabs() {
        const wrap = document.getElementById('app-dash-tabs');
        if (!wrap) return;
        const list = allPages();
        if (!list.some(p => p.id === activeTabId)) activeTabId = list[0].id;
        wrap.innerHTML = list.map(p =>
            `<button type="button" class="app-dash-tab${p.id === activeTabId ? ' active' : ''}" data-tab-id="${p.id}">${p.title}</button>`
        ).join('');
        wrap.querySelectorAll('.app-dash-tab').forEach(btn => {
            btn.onclick = () => {
                activeTabId = btn.dataset.tabId;
                try { localStorage.setItem(STORAGE_TAB_KEY, activeTabId); } catch {}
                renderTabs();
                renderStage();
            };
        });
    }

    function render3x2(page, m) {
        return `<div class="app-grid-3x2">${page.slots.map(slot => {
            const raw = m[slot.metric];
            const accent = ACCENTS[slot.accent] || ACCENTS.CYAN;
            let valueText = 'N/A';
            let progress = 0;
            if (slot.metric === 'ENGINE_TIME') {
                valueText = formatDriveTime(raw);
                progress = Math.min(1, (raw || 0) / 3600);
            } else if (Number.isFinite(raw)) {
                valueText = raw.toFixed(slot.dec);
                progress = (raw - slot.min) / Math.max(0.001, slot.max - slot.min);
            }
            const col = valueText === 'N/A' ? ACCENTS.RED : accent;
            if (slot.style === 'GAUGE_ARC') {
                return `
                    <div class="app-widget-card">
                        <div class="app-w-label">${slot.label}</div>
                        <div class="app-w-gauge-wrap">${gaugeSvg(progress, col, valueText, valueText === 'N/A' ? '' : slot.unit)}</div>
                    </div>`;
            }
            if (slot.style === 'BAR_LINEAR') {
                const pct = Math.max(0, Math.min(100, progress * 100));
                return `
                    <div class="app-widget-card app-w-bar-card">
                        <div class="app-w-bar-head">
                            <span class="app-w-label">${slot.label}</span>
                            <span class="app-w-bar-val tnum" style="color:${col};">${valueText} <small>${valueText === 'N/A' ? '' : slot.unit}</small></span>
                        </div>
                        <div class="app-w-bar-track"><div class="app-w-bar-fill" style="width:${pct.toFixed(1)}%;background:${col};"></div></div>
                    </div>`;
            }
            return `
                <div class="app-widget-card">
                    <div class="app-w-label">${slot.label}</div>
                    <div class="app-w-big tnum" style="color:${valueText === 'N/A' ? ACCENTS.RED : '#f1f5f9'};">${valueText}</div>
                    <div class="app-w-unit" style="color:${col};">${valueText === 'N/A' ? '' : slot.unit}</div>
                </div>`;
        }).join('')}</div>`;
    }

    function renderCorrida(m) {
        const fuelPrice = econState.fuelPricePerL;
        const fuelUsedL = econState.dayFuelUsedL;
        const distKm = econState.dayDistKm;
        const fuelUsedCost = fuelUsedL * fuelPrice;
        const kmCost = distKm > 0.05 ? fuelUsedCost / distKm : 0;
        const kmPrice = distKm > 0.05 ? econState.revenueBrl / distKm : 0;
        const kmMeta = kmCost * 3;
        const metaBrl = fuelUsedCost * 3;
        const avgToday = fuelUsedL > 0.001 ? distKm / fuelUsedL : 0;
        const avgWeek = econState.weekFuelUsedL > 0.001 ? econState.weekDistKm / econState.weekFuelUsedL : avgToday;
        const avgSpeed = econState.dayDriveTimeSec > 10 ? distKm / (econState.dayDriveTimeSec / 3600) : 0;

        const instValid = Number.isFinite(m.INSTANT_FUEL);
        const instText = instValid ? m.INSTANT_FUEL.toFixed(1) : 'N/A';
        const instProg = instValid ? m.INSTANT_FUEL / 30 : 0;

        const ectValid = Number.isFinite(m.COOLANT);
        const ectCol = ectValid ? coolantColorCss(m.COOLANT) : '#8490a3';
        const ectAlert = ectValid && m.COOLANT > 105;

        const mc = (lbl, val, unit, col) => `
            <div class="app-corrida-card">
                <div class="app-c-label">${lbl}</div>
                <div class="app-c-val tnum" style="color:${val === 'N/A' ? ACCENTS.RED : col};">${val}</div>
                ${unit ? `<div class="app-c-unit">${unit}</div>` : ''}
            </div>`;

        return `
            <div class="app-corrida-grid">
                <div class="app-corrida-col">
                    ${mc('KM Cost', `R$ ${kmCost.toFixed(2)}`, '/km', ACCENTS.AMBER)}
                    ${mc('Meta', `R$ ${metaBrl.toFixed(2)}`, '', ACCENTS.GREEN)}
                    ${mc('Fuel Used', fuelUsedL.toFixed(2), 'L', ACCENTS.BLUE)}
                </div>
                <div class="app-corrida-col">
                    ${mc('KM Price', `R$ ${kmPrice.toFixed(2)}`, '/km', ACCENTS.CYAN)}
                    ${mc('KM Meta', `R$ ${kmMeta.toFixed(2)}`, '/km', ACCENTS.VIOLET)}
                    ${mc('Fuel Price', `R$ ${fuelUsedCost.toFixed(2)}`, '', ACCENTS.PINK)}
                </div>
                <div class="app-corrida-col app-corrida-center">
                    <div class="app-corrida-card app-corrida-inst">
                        <div class="app-c-label">Consumo Inst.</div>
                        <div class="app-w-gauge-wrap">${gaugeSvg(instProg, instValid ? ACCENTS.CYAN : ACCENTS.RED, instText, instValid ? 'km/L' : '', 30, 12, 10, 92)}</div>
                    </div>
                    <div class="app-stepper-card">
                        <button type="button" class="app-stepper-btn" data-econ-act="rev-minus">−</button>
                        <div class="app-stepper-mid" data-econ-edit="rev" title="Clique para editar manualmente">
                            <span class="app-c-label">Revenue</span>
                            <strong class="tnum" style="color:${ACCENTS.GREEN};font-size:17px;">R$ ${econState.revenueBrl.toFixed(2)}</strong>
                            <small>clique p/ editar</small>
                        </div>
                        <button type="button" class="app-stepper-btn" data-econ-act="rev-plus">+</button>
                    </div>
                    <div class="app-stepper-card">
                        <button type="button" class="app-stepper-btn" data-econ-act="fuel-minus">−</button>
                        <div class="app-stepper-mid" data-econ-edit="fuel" title="Clique para editar manualmente">
                            <span class="app-c-label">Combustível</span>
                            <strong class="tnum" style="color:${ACCENTS.AMBER};font-size:17px;">R$ ${fuelPrice.toFixed(2)}</strong>
                            <small>clique p/ editar</small>
                        </div>
                        <button type="button" class="app-stepper-btn" data-econ-act="fuel-plus">+</button>
                    </div>
                </div>
                <div class="app-corrida-col">
                    ${mc('Médio (hoje)', avgToday.toFixed(1), 'km/L', ACCENTS.GREEN)}
                    ${mc('Distância (dia)', distKm.toFixed(1), 'km', ACCENTS.BLUE)}
                    ${mc('Vel. Média', Math.round(avgSpeed), 'km/h', ACCENTS.AMBER)}
                </div>
                <div class="app-corrida-col">
                    ${mc('Médio (semana)', avgWeek.toFixed(1), 'km/L', ACCENTS.CYAN)}
                    ${mc('Tempo direção', formatDriveTime(econState.dayDriveTimeSec), '', ACCENTS.VIOLET)}
                    <div class="app-corrida-card" style="border-color:${ectAlert ? ACCENTS.RED : ectCol};background:${ectValid ? ectCol.replace('rgb(', 'rgba(').replace(')', ',0.14)') : '#191f2a'};">
                        <div class="app-c-label" style="color:${ectAlert ? ACCENTS.RED : '#94a3b8'};">${ectAlert ? 'ALERTA MOTOR' : 'Temp. Motor'}</div>
                        <div class="app-w-gauge-wrap">${gaugeSvg(ectValid ? (m.COOLANT - 20) / 100 : 0, ectValid ? ectCol : ACCENTS.RED, ectValid ? `${Math.round(m.COOLANT)}°C` : 'N/A', '', 22, 10, 9, 88)}</div>
                    </div>
                </div>
            </div>`;
    }

    function renderStudioPage(spec, m, stageEl) {
        const layout = spec.layout_json || {};
        const vp = layout.viewport || { width_px: 1024, height_px: 600, dpi: 160 };
        const wDp = Math.round(vp.width_px * 160 / Math.max(1, vp.dpi));
        const hDp = Math.round(vp.height_px * 160 / Math.max(1, vp.dpi));
        const availW = Math.max(320, (stageEl.clientWidth || 960) - 16);
        const scale = Math.min(1.15, availW / wDp);

        const values = { ...m };
        for (const cf of layout.calculated_fields || []) {
            values[cf.id] = evalFormulaSafe(cf.formula, values);
        }

        const widgetsHtml = (layout.widgets || []).map(w => {
            const val = values[w.source_pid];
            const dec = w.decimals ?? 0;
            const valText = Number.isFinite(val) ? val.toFixed(dec) : 'N/A';
            const t = w.thresholds || {};
            let accent = t.ok_color || ACCENTS.CYAN;
            if (!Number.isFinite(val)) accent = ACCENTS.RED;
            else if (t.critical !== undefined && val >= t.critical) accent = t.critical_color || ACCENTS.RED;
            else if (t.warning !== undefined && val >= t.warning) accent = t.warning_color || ACCENTS.AMBER;

            const typo = w.typography || {};
            const st = w.style || {};
            const valSp = typo.size_sp ?? 24;
            const labelSp = typo.label_size_sp ?? 11;
            const unitSp = typo.unit_size_sp ?? 11;
            const norm = Math.max(0, Math.min(1, (val - (w.min ?? 0)) / Math.max(0.001, (w.max ?? 100) - (w.min ?? 0))));
            const fontCss = `font-family:'${typo.family || 'Inter'}',sans-serif;font-weight:${typo.weight || 700};color:${accent};`;

            let inner = '';
            if (w.type === 'RADIAL_GAUGE') {
                inner = `<div style="font-size:${labelSp}px;color:#8490a3;">${w.label}</div>` +
                    gaugeSvg(norm, accent, valText, w.unit || '', valSp, unitSp, st.stroke_width_dp ?? 9, st.gauge_scale_pct ?? 82);
            } else if (w.type === 'LINEAR_BAR') {
                inner = `
                    <div style="width:100%;display:flex;justify-content:space-between;align-items:baseline;margin-bottom:5px;">
                        <span style="font-size:${labelSp}px;color:#8490a3;">${w.label}</span>
                        <span class="tnum" style="${fontCss}font-size:${valSp}px;">${valText} <small style="font-size:${unitSp}px;">${w.unit || ''}</small></span>
                    </div>
                    <div style="width:${st.bar_width_pct ?? 100}%;height:${st.bar_height_dp ?? 12}px;border-radius:99px;background:#273040;overflow:hidden;">
                        <div style="width:${(norm * 100).toFixed(1)}%;height:100%;background:${accent};border-radius:99px;"></div>
                    </div>`;
            } else if (w.type === 'SPARKLINE_CHART') {
                const hist = sparkHistory[w.id] || [val, val];
                const pts = hist.map((v, i) => {
                    const px = (i / Math.max(1, hist.length - 1)) * 100;
                    const py = 38 - Math.max(0, Math.min(1, ((Number.isFinite(v) ? v : 0) - (w.min ?? 0)) / Math.max(0.001, (w.max ?? 100) - (w.min ?? 0)))) * 34;
                    return `${px.toFixed(1)},${py.toFixed(1)}`;
                }).join(' ');
                inner = `
                    <div style="width:100%;display:flex;justify-content:space-between;align-items:baseline;">
                        <span style="font-size:${labelSp}px;color:#8490a3;">${w.label}</span>
                        <strong class="tnum" style="${fontCss}font-size:${valSp}px;">${valText} <small style="font-size:${unitSp}px;">${w.unit || ''}</small></strong>
                    </div>
                    <svg viewBox="0 0 100 40" preserveAspectRatio="none" style="width:100%;height:${st.chart_height_pct ?? 70}%;margin-top:4px;">
                        <polyline fill="none" stroke="${accent}" stroke-width="${st.line_width_dp ?? 2.2}" points="${pts}"/>
                    </svg>`;
            } else if (w.type === 'STATUS_BADGE') {
                inner = `<div style="padding:${st.badge_pad_y_dp ?? 6}px ${st.badge_pad_x_dp ?? 14}px;border-radius:99px;background:${accent}33;border:1px solid ${accent};color:${accent};font-weight:800;"><span style="font-size:${labelSp}px;">${w.label}: </span><span style="font-size:${valSp}px;">${valText}</span><span style="font-size:${unitSp}px;"> ${w.unit || ''}</span></div>`;
            } else if (w.type === 'ACTION_STEPPER') {
                const sv = Number.isFinite(Number(w.value)) ? Number(w.value).toFixed(dec) : valText;
                const bs = st.button_size_dp ?? 32;
                const br = st.button_radius_dp ?? 8;
                inner = `
                    <div style="font-size:${labelSp}px;color:#8490a3;">${w.label}</div>
                    <div style="width:100%;display:flex;align-items:center;justify-content:space-between;gap:8px;">
                        <span style="width:${bs}px;height:${bs}px;border-radius:${br}px;background:rgba(255,255,255,0.08);display:grid;place-items:center;font-weight:800;">−</span>
                        <span class="tnum" style="${fontCss}font-size:${valSp}px;">${sv}</span>
                        <span style="width:${bs}px;height:${bs}px;border-radius:${br}px;background:rgba(255,255,255,0.08);display:grid;place-items:center;font-weight:800;">+</span>
                    </div>
                    <div style="font-size:${unitSp}px;color:#8490a3;">${w.unit || ''}</div>`;
            } else {
                const gap = st.gap_dp ?? 4;
                inner = `
                    <div style="font-size:${labelSp}px;color:#8490a3;margin-bottom:${gap}px;">${w.label}</div>
                    <div class="tnum" style="${fontCss}font-size:${valSp}px;">${valText}</div>
                    <div style="font-size:${unitSp}px;color:#cbd5e1;margin-top:${gap}px;">${w.unit || ''}</div>`;
            }

            return `<div class="app-studio-widget" style="left:${w.x_dp}px;top:${w.y_dp}px;width:${w.w_dp}px;height:${w.h_dp}px;background:${st.bg || '#191f2a'};border:${st.border_width_dp ?? 1}px solid ${st.border || '#252d3d'};border-radius:${st.radius_dp ?? 12}px;opacity:${st.opacity ?? 1};padding:${st.padding_dp ?? 8}px;">${inner}</div>`;
        }).join('');

        return `
            <div style="width:100%;overflow:hidden;display:flex;justify-content:center;">
                <div style="width:${Math.round(wDp * scale)}px;height:${Math.round(hDp * scale)}px;position:relative;">
                    <div class="app-studio-canvas" style="width:${wDp}px;height:${hDp}px;background:${layout.background_color || '#0f1319'};transform:scale(${scale});transform-origin:top left;">${widgetsHtml}</div>
                </div>
            </div>`;
    }

    function wireCorridaActions(stageEl) {
        stageEl.querySelectorAll('[data-econ-act]').forEach(btn => {
            btn.onclick = () => {
                const act = btn.dataset.econAct;
                if (act === 'rev-minus') econState.revenueBrl = Math.max(0, econState.revenueBrl - 1);
                if (act === 'rev-plus') econState.revenueBrl += 1;
                if (act === 'fuel-minus') econState.fuelPricePerL = Math.max(0, Number((econState.fuelPricePerL - 0.1).toFixed(2)));
                if (act === 'fuel-plus') econState.fuelPricePerL = Number((econState.fuelPricePerL + 0.1).toFixed(2));
                saveEconomyState();
                renderStage();
            };
        });
        stageEl.querySelectorAll('[data-econ-edit]').forEach(el => {
            el.onclick = () => {
                const isRev = el.dataset.econEdit === 'rev';
                const val = prompt(isRev ? 'Editar Revenue (R$):' : 'Editar Combustível (R$/L):',
                    isRev ? econState.revenueBrl.toFixed(2) : econState.fuelPricePerL.toFixed(2));
                if (val == null) return;
                const parsed = Number(val.replace(',', '.').trim());
                if (Number.isFinite(parsed) && parsed >= 0) {
                    if (isRev) econState.revenueBrl = parsed;
                    else econState.fuelPricePerL = parsed;
                    saveEconomyState();
                    renderStage();
                }
            };
        });
    }

    function renderStage() {
        const stageEl = document.getElementById('app-dash-stage');
        if (!stageEl) return;
        const page = allPages().find(p => p.id === activeTabId) || BUILTIN_PAGES[0];
        const m = extractMetrics(latestTelemetry || {});
        if (page.kind === 'corrida') {
            stageEl.innerHTML = renderCorrida(m);
            wireCorridaActions(stageEl);
        } else if (page.kind === 'studio') {
            stageEl.innerHTML = renderStudioPage(page.spec, m, stageEl);
        } else {
            stageEl.innerHTML = render3x2(page, m);
        }
    }

    function updateTelemetry(d) {
        if (!d) return;
        latestTelemetry = d;
        const ts = d.ultimo_contato ? Date.parse(d.ultimo_contato) : Date.now();
        if (lastSampleTs !== null && ts > lastSampleTs) {
            const dtSec = Math.min(30, (ts - lastSampleTs) / 1000);
            const spd = Number(d.speed) || 0;
            const fr = Number(d.fuel_rate) || 0;
            const rpm = Number(d.rpm) || 0;
            econState.dayDistKm += spd * (dtSec / 3600);
            econState.dayFuelUsedL += fr * (dtSec / 3600);
            econState.weekDistKm += spd * (dtSec / 3600);
            econState.weekFuelUsedL += fr * (dtSec / 3600);
            if (rpm >= 300) econState.dayDriveTimeSec += dtSec;
            saveEconomyState();
        }
        lastSampleTs = ts;
        const m = extractMetrics(d);
        for (const sp of studioPages) {
            for (const w of sp.layout_json?.widgets || []) {
                if (w.type === 'SPARKLINE_CHART' && Number.isFinite(m[w.source_pid])) {
                    const arr = (sparkHistory[w.id] ||= []);
                    arr.push(m[w.source_pid]);
                    if (arr.length > 24) arr.shift();
                }
            }
        }
        renderStage();
    }

    async function loadTodayStats(apiBase, deviceId) {
        if (!deviceId) return;
        try {
            const res = await fetch(`${apiBase}/api/veiculos/${encodeURIComponent(deviceId)}/historico?minutos=720&limit=2000`);
            if (!res.ok) return;
            const pts = await res.json();
            if (!Array.isArray(pts) || !pts.length) return;
            let dist = 0, fuel = 0, driveSec = 0, prev = null;
            for (const p of pts) {
                const ts = Date.parse(p.timestamp);
                if (prev !== null && Number.isFinite(ts) && ts > prev) {
                    const dt = Math.min(30, (ts - prev) / 1000);
                    dist += (Number(p.speed) || 0) * (dt / 3600);
                    fuel += (Number(p.fuel_rate) || 0) * (dt / 3600);
                    if ((Number(p.rpm) || 0) >= 300) driveSec += dt;
                }
                prev = ts;
            }
            econState.dayDistKm = Math.max(econState.dayDistKm, dist);
            econState.dayFuelUsedL = Math.max(econState.dayFuelUsedL, fuel);
            econState.dayDriveTimeSec = Math.max(econState.dayDriveTimeSec, driveSec);
            econState.weekDistKm = Math.max(econState.weekDistKm, econState.dayDistKm);
            econState.weekFuelUsedL = Math.max(econState.weekFuelUsedL, econState.dayFuelUsedL);
            saveEconomyState();
            renderStage();
        } catch {}
    }

    async function loadStudioPages(apiBase, session) {
        try {
            const headers = {};
            if (session?.token) headers['Authorization'] = `Bearer ${session.token}`;
            if (session?.email) headers['X-Client-Email'] = session.email;
            if (session?.device_id) headers['X-Device-Id'] = session.device_id;
            const res = await fetch(`${apiBase}/api/dashboards`, { headers });
            if (!res.ok) return;
            const data = await res.json();
            studioPages = (data.pages || []).filter(p => p && p.is_active !== false && !p.deleted_at);
            renderTabs();
            renderStage();
        } catch {}
    }

    function init() {
        const stageEl = document.getElementById('app-dash-stage');
        if (stageEl) {
            let touchStartX = null;
            stageEl.addEventListener('touchstart', e => { touchStartX = e.changedTouches[0].clientX; }, { passive: true });
            stageEl.addEventListener('touchend', e => {
                if (touchStartX === null) return;
                const dx = e.changedTouches[0].clientX - touchStartX;
                touchStartX = null;
                if (Math.abs(dx) < 60) return;
                const list = allPages();
                const idx = list.findIndex(p => p.id === activeTabId);
                const next = dx < 0 ? Math.min(list.length - 1, idx + 1) : Math.max(0, idx - 1);
                if (next !== idx) {
                    activeTabId = list[next].id;
                    try { localStorage.setItem(STORAGE_TAB_KEY, activeTabId); } catch {}
                    renderTabs();
                    renderStage();
                }
            }, { passive: true });
        }
        window.addEventListener('resize', () => {
            if (activeTabId.startsWith('studio:')) renderStage();
        });
        renderTabs();
        renderStage();
    }

    window.AppDashboards = { init, updateTelemetry, loadTodayStats, loadStudioPages, renderStage };
})();

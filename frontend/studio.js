/* Ferrum Dashboard Studio — Logic (DPI-aware WYSIWYG editor + live preview + sync) */
(() => {
    const API_URL = (location.hostname === 'localhost' || location.protocol === 'file:')
        ? 'https://node0.jerffmar.com'
        : location.origin;

    const FALLBACK_CATALOG = {
        viewport_presets: [
            { id: '1024x600@160', label: '1024×600 @ 160dpi (mdpi)', width_px: 1024, height_px: 600, dpi: 160 },
            { id: '1280x720@240', label: '1280×720 @ 240dpi (hdpi)', width_px: 1280, height_px: 720, dpi: 240 },
            { id: '1280x800@160', label: '1280×800 @ 160dpi', width_px: 1280, height_px: 800, dpi: 160 },
            { id: '1920x720@240', label: '1920×720 @ 240dpi (ultrawide)', width_px: 1920, height_px: 720, dpi: 240 },
        ],
        pids: [
            { id: 'PID_010C', category: 'Motor', label: 'RPM do Motor', unit: 'rpm', min: 0, max: 7000, sample_value: 2450 },
            { id: 'PID_010D', category: 'Transmissão', label: 'Velocidade', unit: 'km/h', min: 0, max: 200, sample_value: 72 },
            { id: 'PID_0105', category: 'Motor', label: 'Temp. Água (ECT)', unit: '°C', min: 20, max: 120, sample_value: 89 },
            { id: 'PID_010B', category: 'Motor', label: 'MAP (Admissão)', unit: 'kPa', min: 10, max: 120, sample_value: 46 },
            { id: 'PID_010F', category: 'Motor', label: 'Temp. Admissão (IAT)', unit: '°C', min: -10, max: 80, sample_value: 36 },
            { id: 'PID_0111', category: 'Motor', label: 'Borboleta (TPS)', unit: '%', min: 0, max: 100, sample_value: 24 },
            { id: 'PID_0104', category: 'Motor', label: 'Carga do Motor', unit: '%', min: 0, max: 100, sample_value: 38 },
            { id: 'PID_010E', category: 'Motor', label: 'Avanço Ignição', unit: '°', min: -10, max: 45, sample_value: 16.5 },
            { id: 'PID_0142', category: 'Motor', label: 'Tensão Bateria', unit: 'V', min: 10, max: 16, sample_value: 13.8 },
            { id: 'PID_0106', category: 'Combustível', label: 'STFT Curto', unit: '%', min: -25, max: 25, sample_value: 1.6 },
            { id: 'PID_0107', category: 'Combustível', label: 'LTFT Longo', unit: '%', min: -25, max: 25, sample_value: 0.8 },
            { id: 'PID_012F', category: 'Combustível', label: 'Nível Combustível', unit: '%', min: 0, max: 100, sample_value: 62 },
            { id: 'PID_0152', category: 'Combustível', label: 'Etanol Est.', unit: '%', min: 0, max: 100, sample_value: 27 },
            { id: 'PID_FUEL_LPH', category: 'Sensores Virtuais', label: 'Vazão Combustível', unit: 'L/h', min: 0, max: 20, sample_value: 4.2 },
            { id: 'PID_INSTANT_KML', category: 'Sensores Virtuais', label: 'Consumo Inst.', unit: 'km/L', min: 0, max: 30, sample_value: 14.8 },
            { id: 'PID_AVG_KML', category: 'Sensores Virtuais', label: 'Consumo Médio', unit: 'km/L', min: 0, max: 30, sample_value: 12.6 },
        ]
    };

    const FONT_FAMILIES = ['Roboto', 'JetBrains Mono', 'Orbitron', 'Inter', 'Barlow Condensed'];
    const WIDGET_TYPES = ['KPI_CARD', 'RADIAL_GAUGE', 'LINEAR_BAR', 'SPARKLINE_CHART', 'STATUS_BADGE'];

    let catalog = FALLBACK_CATALOG;
    let pages = [];
    let currentPageIdx = 0;
    let selectedWidgetId = null;
    let inspectorTab = 'data';
    let zoom = 1;
    let snapSize = 16;
    let previewMode = false;
    let previewTimer = null;
    let simPhase = 0;
    let simValues = {};
    let sparkHistory = {};
    let undoStack = [];
    let redoStack = [];

    function getSession() {
        try {
            return JSON.parse(sessionStorage.getItem('autometrics_session') || localStorage.getItem('autometrics_auth') || 'null');
        } catch { return null; }
    }

    function authHeaders() {
        const s = getSession();
        const h = { 'Content-Type': 'application/json' };
        if (s?.token) h['Authorization'] = `Bearer ${s.token}`;
        if (s?.email) h['X-Client-Email'] = s.email;
        if (s?.device_id) h['X-Device-Id'] = s.device_id;
        return h;
    }

    function showToast(msg, isErr = false) {
        const el = document.getElementById('toast');
        el.textContent = msg;
        el.style.borderColor = isErr ? '#f25f5c' : '#29d3e8';
        el.style.display = 'block';
        clearTimeout(el._t);
        el._t = setTimeout(() => el.style.display = 'none', 2800);
    }

    function makeDefaultPage(name = 'Cockpit Studio') {
        return {
            _remoteId: null,
            name,
            layout_json: {
                schema_version: 1,
                name,
                order: 0,
                version: 1,
                updated_at: new Date().toISOString(),
                background_color: '#0f1319',
                grid_columns: 12,
                grid_rows: 8,
                viewport: { preset: '1024x600@160', width_px: 1024, height_px: 600, dpi: 160, safe_area_dp: 0 },
                calculated_fields: [
                    { id: 'CALC_RPM_K', label: 'RPM x1000', formula: 'PID_010C / 1000', unit: 'krpm', decimals: 2 }
                ],
                widgets: [
                    {
                        id: 'w_rpm', type: 'RADIAL_GAUGE', x_dp: 24, y_dp: 24, w_dp: 280, h_dp: 240,
                        source_pid: 'PID_010C', label: 'RPM', unit: 'rpm', decimals: 0, min: 0, max: 7000,
                        thresholds: { warning: 5000, critical: 6200, ok_color: '#29d3e8', warning_color: '#f6b93b', critical_color: '#f25f5c' },
                        typography: { family: 'JetBrains Mono', weight: 700, size_sp: 28, align: 'center', tabular: true },
                        style: { bg: '#191f2a', border: '#252d3d', radius_dp: 12, opacity: 1, padding_dp: 10, text_color: '#f1f5f9' }
                    },
                    {
                        id: 'w_speed', type: 'KPI_CARD', x_dp: 328, y_dp: 24, w_dp: 240, h_dp: 144,
                        source_pid: 'PID_010D', label: 'Velocidade', unit: 'km/h', decimals: 0, min: 0, max: 200,
                        thresholds: { warning: 110, critical: 140, ok_color: '#3dd68c', warning_color: '#f6b93b', critical_color: '#f25f5c' },
                        typography: { family: 'Orbitron', weight: 700, size_sp: 34, align: 'center', tabular: true },
                        style: { bg: '#191f2a', border: '#252d3d', radius_dp: 12, opacity: 1, padding_dp: 10, text_color: '#f1f5f9' }
                    },
                    {
                        id: 'w_coolant', type: 'LINEAR_BAR', x_dp: 328, y_dp: 192, w_dp: 240, h_dp: 96,
                        source_pid: 'PID_0105', label: 'Temp. Motor', unit: '°C', decimals: 0, min: 20, max: 120,
                        thresholds: { warning: 95, critical: 105, ok_color: '#3dd68c', warning_color: '#f6b93b', critical_color: '#f25f5c' },
                        typography: { family: 'JetBrains Mono', weight: 700, size_sp: 22, align: 'left', tabular: true },
                        style: { bg: '#191f2a', border: '#252d3d', radius_dp: 12, opacity: 1, padding_dp: 10, text_color: '#f1f5f9' }
                    }
                ]
            }
        };
    }

    function curPage() { return pages[currentPageIdx]; }
    function curLayout() { return curPage().layout_json; }
    function viewportDp(vp) {
        return { w: Math.round(vp.width_px * 160 / vp.dpi), h: Math.round(vp.height_px * 160 / vp.dpi) };
    }

    function pushUndo() {
        undoStack.push(JSON.stringify(pages));
        if (undoStack.length > 40) undoStack.shift();
        redoStack = [];
    }

    function evalFormulaSafe(expr, values) {
        try {
            const safe = expr
                .replace(/\bmin\s*\(/gi, 'Math.min(')
                .replace(/\bmax\s*\(/gi, 'Math.max(')
                .replace(/\babs\s*\(/gi, 'Math.abs(')
                .replace(/\bround\s*\(/gi, 'Math.round(')
                .replace(/\bsqrt\s*\(/gi, 'Math.sqrt(')
                .replace(/\bclamp\s*\(([^,]+),([^,]+),([^)]+)\)/gi, 'Math.min(Math.max($1,$2),$3)')
                .replace(/\bif\s*\(([^,]+),([^,]+),([^)]+)\)/gi, '(($1)?($2):($3))')
                .replace(/\b(PID_[A-Z0-9_]+|CALC_[A-Z0-9_]+)\b/g, (m) => Number(values[m] ?? 0));
            if (/[^0-9+\-*/().,?:<>=!\sMathminaxbsroundqrt]/.test(safe)) return NaN;
            return Number(Function('"use strict";return (' + safe + ')')());
        } catch { return NaN; }
    }

    function getCurrentValue(sourceId) {
        const values = { ...simValues };
        for (const p of catalog.pids) {
            if (values[p.id] === undefined) values[p.id] = p.sample_value;
        }
        for (const cf of curLayout().calculated_fields || []) {
            values[cf.id] = evalFormulaSafe(cf.formula, values);
        }
        return values[sourceId];
    }

    function thresholdColor(w, val) {
        const t = w.thresholds || {};
        if (Number.isFinite(val)) {
            if (t.critical !== undefined && val >= t.critical) return t.critical_color || '#f25f5c';
            if (t.warning !== undefined && val >= t.warning) return t.warning_color || '#f6b93b';
        }
        return t.ok_color || '#29d3e8';
    }

    function renderCatalog() {
        const q = (document.getElementById('pid-search').value || '').toLowerCase();
        const calcWrap = document.getElementById('calc-fields-list');
        const calcs = curLayout().calculated_fields || [];
        calcWrap.innerHTML = calcs.length ? '<div class="cat-title">Campos Calculados</div>' : '';
        calcs.filter(c => !q || c.label.toLowerCase().includes(q) || c.id.toLowerCase().includes(q)).forEach(c => {
            const el = document.createElement('div');
            el.className = 'pid-item';
            el.draggable = true;
            el.innerHTML = `<div><strong>${c.label}</strong><span>${c.id} = ${c.formula}</span></div><span class="pid-unit">${c.unit || ''}</span>`;
            el.ondragstart = e => e.dataTransfer.setData('text/plain', JSON.stringify({ id: c.id, label: c.label, unit: c.unit, min: 0, max: 100 }));
            calcWrap.appendChild(el);
        });

        const wrap = document.getElementById('pid-catalog-list');
        wrap.innerHTML = '';
        const byCat = {};
        for (const p of catalog.pids) {
            if (q && !p.label.toLowerCase().includes(q) && !p.id.toLowerCase().includes(q)) continue;
            (byCat[p.category] ||= []).push(p);
        }
        for (const [cat, items] of Object.entries(byCat)) {
            const h = document.createElement('div');
            h.className = 'cat-title';
            h.textContent = cat;
            wrap.appendChild(h);
            for (const p of items) {
                const el = document.createElement('div');
                el.className = 'pid-item';
                el.draggable = true;
                el.innerHTML = `<div><strong>${p.label}</strong><span>${p.id}</span></div><span class="pid-unit">${p.unit}</span>`;
                el.ondragstart = e => e.dataTransfer.setData('text/plain', JSON.stringify(p));
                wrap.appendChild(el);
            }
        }
    }

    function renderRulers(wDp, hDp) {
        const rt = document.getElementById('ruler-top');
        const rl = document.getElementById('ruler-left');
        rt.innerHTML = '';
        rl.innerHTML = '';
        for (let x = 0; x <= wDp; x += 100) {
            const t = document.createElement('div');
            t.className = 'ruler-tick-x';
            t.style.left = `${x}px`;
            t.textContent = x;
            rt.appendChild(t);
        }
        for (let y = 0; y <= hDp; y += 100) {
            const t = document.createElement('div');
            t.className = 'ruler-tick-y';
            t.style.top = `${y}px`;
            t.textContent = y;
            rl.appendChild(t);
        }
    }

    function renderWidgetInner(w, val, accent) {
        const dec = w.decimals ?? 0;
        const valText = Number.isFinite(val) ? val.toFixed(dec) : 'N/A';
        const typo = w.typography || {};
        const style = w.style || {};
        const fontCss = `font-family:'${typo.family || 'Inter'}',sans-serif;font-weight:${typo.weight || 700};font-size:${typo.size_sp || 24}px;color:${style.text_color || '#f1f5f9'};text-align:${typo.align || 'center'};`;
        const norm = Math.max(0, Math.min(1, (val - (w.min ?? 0)) / Math.max(0.001, (w.max ?? 100) - (w.min ?? 0))));

        if (w.type === 'RADIAL_GAUGE') {
            const r = 42, circ = 2 * Math.PI * r, arc = circ * 0.75, off = arc * (1 - norm);
            return `
                <div style="font-size:11px;color:#8490a3;margin-bottom:2px;">${w.label}</div>
                <svg viewBox="0 0 110 100" style="width:100%;max-height:78%;">
                    <circle cx="55" cy="55" r="${r}" fill="none" stroke="#273040" stroke-width="9" stroke-linecap="round"
                        stroke-dasharray="${arc} ${circ}" transform="rotate(135 55 55)"/>
                    <circle cx="55" cy="55" r="${r}" fill="none" stroke="${accent}" stroke-width="9" stroke-linecap="round"
                        stroke-dasharray="${arc} ${circ}" stroke-dashoffset="${off}" transform="rotate(135 55 55)"/>
                    <text x="55" y="59" text-anchor="middle" fill="${style.text_color || '#f1f5f9'}" style="font-family:'${typo.family || 'JetBrains Mono'}',sans-serif;font-weight:${typo.weight || 700};font-size:${Math.min(26, typo.size_sp || 22)}px;">${valText}</text>
                    <text x="55" y="75" text-anchor="middle" fill="${accent}" style="font-size:10px;font-weight:700;">${w.unit || ''}</text>
                </svg>`;
        }
        if (w.type === 'LINEAR_BAR') {
            return `
                <div style="width:100%;display:flex;justify-content:space-between;align-items:baseline;margin-bottom:6px;">
                    <span style="font-size:11px;color:#8490a3;">${w.label}</span>
                    <span class="tnum" style="${fontCss}font-size:${Math.min(24, typo.size_sp || 20)}px;color:${accent};">${valText} <small style="font-size:11px;">${w.unit || ''}</small></span>
                </div>
                <div style="width:100%;height:12px;border-radius:99px;background:#273040;overflow:hidden;">
                    <div style="width:${(norm * 100).toFixed(1)}%;height:100%;background:${accent};border-radius:99px;"></div>
                </div>`;
        }
        if (w.type === 'SPARKLINE_CHART') {
            const hist = sparkHistory[w.id] || [val, val * 0.92, val * 1.04, val * 0.98, val];
            const pts = hist.map((v, i) => {
                const px = (i / Math.max(1, hist.length - 1)) * 100;
                const py = 38 - Math.max(0, Math.min(1, (v - (w.min ?? 0)) / Math.max(0.001, (w.max ?? 100) - (w.min ?? 0)))) * 34;
                return `${px.toFixed(1)},${py.toFixed(1)}`;
            }).join(' ');
            return `
                <div style="width:100%;display:flex;justify-content:space-between;font-size:11px;color:#8490a3;">
                    <span>${w.label}</span><strong style="color:${accent};">${valText} ${w.unit || ''}</strong>
                </div>
                <svg viewBox="0 0 100 40" preserveAspectRatio="none" style="width:100%;flex:1;margin-top:4px;">
                    <polyline fill="none" stroke="${accent}" stroke-width="2.2" points="${pts}"/>
                </svg>`;
        }
        if (w.type === 'STATUS_BADGE') {
            return `<div style="padding:6px 14px;border-radius:99px;background:${accent}33;border:1px solid ${accent};color:${accent};font-weight:800;font-size:${typo.size_sp || 14}px;">${w.label}: ${valText} ${w.unit || ''}</div>`;
        }
        return `
            <div style="font-size:11px;color:#8490a3;margin-bottom:4px;">${w.label}</div>
            <div class="tnum" style="${fontCss}color:${accent};">${valText}</div>
            <div style="font-size:11px;color:#cbd5e1;margin-top:2px;">${w.unit || ''}</div>`;
    }

    function renderCanvas() {
        const layout = curLayout();
        const vp = layout.viewport;
        const { w: wDp, h: hDp } = viewportDp(vp);
        const canvas = document.getElementById('headunit-canvas');
        canvas.style.width = `${wDp}px`;
        canvas.style.height = `${hDp}px`;
        canvas.style.backgroundColor = layout.background_color || '#0f1319';
        document.getElementById('viewport-wrapper').style.transform = `scale(${zoom})`;
        document.getElementById('canvas-meta-badge').textContent = `${vp.width_px}×${vp.height_px} px @ ${vp.dpi} dpi → ${wDp}×${hDp} dp`;
        renderRulers(wDp, hDp);

        canvas.innerHTML = '';
        for (const wg of layout.widgets || []) {
            const el = document.createElement('div');
            el.className = 'studio-widget' + (wg.id === selectedWidgetId ? ' selected' : '');
            el.style.left = `${wg.x_dp}px`;
            el.style.top = `${wg.y_dp}px`;
            el.style.width = `${wg.w_dp}px`;
            el.style.height = `${wg.h_dp}px`;
            el.style.background = wg.style?.bg || '#191f2a';
            el.style.borderColor = wg.style?.border || '#252d3d';
            el.style.borderRadius = `${wg.style?.radius_dp ?? 12}px`;
            el.style.opacity = wg.style?.opacity ?? 1;
            el.style.padding = `${wg.style?.padding_dp ?? 8}px`;

            const val = getCurrentValue(wg.source_pid);
            const accent = thresholdColor(wg, val);
            const warnHtml = (wg.typography?.size_sp ?? 16) < 12 ? '<span class="w-warn">&lt;12sp</span>' : '';
            el.innerHTML = `${warnHtml}${renderWidgetInner(wg, val, accent)}<div class="resize-handle"></div>`;

            el.addEventListener('mousedown', (e) => {
                if (previewMode) return;
                e.stopPropagation();
                selectedWidgetId = wg.id;
                renderCanvas();
                renderInspector();
                const isResize = e.target.classList.contains('resize-handle');
                const startX = e.clientX, startY = e.clientY;
                const origX = wg.x_dp, origY = wg.y_dp, origW = wg.w_dp, origH = wg.h_dp;
                pushUndo();
                const onMove = (ev) => {
                    const dx = (ev.clientX - startX) / zoom;
                    const dy = (ev.clientY - startY) / zoom;
                    const snap = (v) => snapSize > 0 ? Math.round(v / snapSize) * snapSize : Math.round(v);
                    if (isResize) {
                        wg.w_dp = Math.max(80, snap(origW + dx));
                        wg.h_dp = Math.max(56, snap(origH + dy));
                    } else {
                        wg.x_dp = Math.max(0, Math.min(wDp - wg.w_dp, snap(origX + dx)));
                        wg.y_dp = Math.max(0, Math.min(hDp - wg.h_dp, snap(origY + dy)));
                    }
                    renderCanvas();
                };
                const onUp = () => {
                    window.removeEventListener('mousemove', onMove);
                    window.removeEventListener('mouseup', onUp);
                    renderInspector();
                };
                window.addEventListener('mousemove', onMove);
                window.addEventListener('mouseup', onUp);
            });
            canvas.appendChild(el);
        }
    }

    function renderInspector() {
        const wrap = document.getElementById('inspector-content');
        const wg = (curLayout().widgets || []).find(w => w.id === selectedWidgetId);
        if (!wg) {
            wrap.innerHTML = '<p style="color:var(--text-3);font-size:12px;">Selecione um widget no canvas ou arraste um PID da esquerda.</p>';
            return;
        }
        const allSources = [
            ...catalog.pids.map(p => ({ id: p.id, label: `${p.label} (${p.id})` })),
            ...(curLayout().calculated_fields || []).map(c => ({ id: c.id, label: `ƒ ${c.label} (${c.id})` }))
        ];

        if (inspectorTab === 'data') {
            wrap.innerHTML = `
                <div class="field-row"><label>Tipo de Widget</label>
                    <select id="i-type" class="ctrl-select">${WIDGET_TYPES.map(t => `<option value="${t}" ${wg.type === t ? 'selected' : ''}>${t}</option>`).join('')}</select>
                </div>
                <div class="field-row"><label>Fonte (PID / Fórmula)</label>
                    <select id="i-src" class="ctrl-select">${allSources.map(s => `<option value="${s.id}" ${wg.source_pid === s.id ? 'selected' : ''}>${s.label}</option>`).join('')}</select>
                </div>
                <div class="field-row"><label>Rótulo</label><input id="i-label" class="ctrl-input" value="${wg.label || ''}"></div>
                <div class="field-grid-2">
                    <div class="field-row"><label>Unidade</label><input id="i-unit" class="ctrl-input" value="${wg.unit || ''}"></div>
                    <div class="field-row"><label>Decimais</label><input id="i-dec" type="number" class="ctrl-input" value="${wg.decimals ?? 0}" min="0" max="4"></div>
                </div>
                <div class="field-grid-2">
                    <div class="field-row"><label>Mínimo</label><input id="i-min" type="number" class="ctrl-input" value="${wg.min ?? 0}"></div>
                    <div class="field-row"><label>Máximo</label><input id="i-max" type="number" class="ctrl-input" value="${wg.max ?? 100}"></div>
                </div>
                <div class="field-grid-2">
                    <div class="field-row"><label>Alerta (warn)</label><input id="i-warn" type="number" class="ctrl-input" value="${wg.thresholds?.warning ?? ''}"></div>
                    <div class="field-row"><label>Crítico (crit)</label><input id="i-crit" type="number" class="ctrl-input" value="${wg.thresholds?.critical ?? ''}"></div>
                </div>
                <div class="field-grid-2">
                    <div class="field-row"><label>Cor OK</label><input id="i-col-ok" type="color" class="color-input" value="${wg.thresholds?.ok_color || '#29d3e8'}"></div>
                    <div class="field-row"><label>Cor Crítico</label><input id="i-col-crit" type="color" class="color-input" value="${wg.thresholds?.critical_color || '#f25f5c'}"></div>
                </div>
                <div class="field-grid-2">
                    <div class="field-row"><label>X (dp)</label><input id="i-x" type="number" class="ctrl-input" value="${wg.x_dp}"></div>
                    <div class="field-row"><label>Y (dp)</label><input id="i-y" type="number" class="ctrl-input" value="${wg.y_dp}"></div>
                    <div class="field-row"><label>Largura (dp)</label><input id="i-w" type="number" class="ctrl-input" value="${wg.w_dp}"></div>
                    <div class="field-row"><label>Altura (dp)</label><input id="i-h" type="number" class="ctrl-input" value="${wg.h_dp}"></div>
                </div>
                <button id="i-del" class="btn btn-danger" style="width:100%;justify-content:center;margin-top:8px;">Remover Widget</button>
            `;
            const bind = (id, fn) => document.getElementById(id).oninput = (e) => { fn(e.target.value); renderCanvas(); };
            bind('i-type', v => wg.type = v);
            bind('i-src', v => wg.source_pid = v);
            bind('i-label', v => wg.label = v);
            bind('i-unit', v => wg.unit = v);
            bind('i-dec', v => wg.decimals = parseInt(v) || 0);
            bind('i-min', v => wg.min = parseFloat(v) || 0);
            bind('i-max', v => wg.max = parseFloat(v) || 100);
            bind('i-warn', v => (wg.thresholds ||= {}).warning = v === '' ? undefined : parseFloat(v));
            bind('i-crit', v => (wg.thresholds ||= {}).critical = v === '' ? undefined : parseFloat(v));
            bind('i-col-ok', v => (wg.thresholds ||= {}).ok_color = v);
            bind('i-col-crit', v => (wg.thresholds ||= {}).critical_color = v);
            bind('i-x', v => wg.x_dp = Math.max(0, parseInt(v) || 0));
            bind('i-y', v => wg.y_dp = Math.max(0, parseInt(v) || 0));
            bind('i-w', v => wg.w_dp = Math.max(80, parseInt(v) || 80));
            bind('i-h', v => wg.h_dp = Math.max(56, parseInt(v) || 56));
            document.getElementById('i-del').onclick = () => {
                pushUndo();
                curLayout().widgets = curLayout().widgets.filter(w => w.id !== wg.id);
                selectedWidgetId = null;
                renderCanvas();
                renderInspector();
            };
        } else {
            const typo = wg.typography || {};
            const st = wg.style || {};
            wrap.innerHTML = `
                <div class="field-row"><label>Família de Fonte</label>
                    <select id="s-font" class="ctrl-select">${FONT_FAMILIES.map(f => `<option value="${f}" ${typo.family === f ? 'selected' : ''}>${f}</option>`).join('')}</select>
                </div>
                <div class="field-grid-2">
                    <div class="field-row"><label>Peso</label>
                        <select id="s-weight" class="ctrl-select">${[400,500,600,700,800,900].map(wt => `<option value="${wt}" ${(typo.weight||700) == wt ? 'selected' : ''}>${wt}</option>`).join('')}</select>
                    </div>
                    <div class="field-row"><label>Tamanho (sp)</label><input id="s-size" type="number" class="ctrl-input" value="${typo.size_sp ?? 24}" min="8" max="72"></div>
                </div>
                <div class="field-grid-2">
                    <div class="field-row"><label>Cor Fundo</label><input id="s-bg" type="color" class="color-input" value="${st.bg || '#191f2a'}"></div>
                    <div class="field-row"><label>Cor Texto</label><input id="s-fg" type="color" class="color-input" value="${st.text_color || '#f1f5f9'}"></div>
                    <div class="field-row"><label>Cor Borda</label><input id="s-bd" type="color" class="color-input" value="${st.border || '#252d3d'}"></div>
                    <div class="field-row"><label>Raio (dp)</label><input id="s-rad" type="number" class="ctrl-input" value="${st.radius_dp ?? 12}" min="0" max="40"></div>
                </div>
                <div class="field-grid-2">
                    <div class="field-row"><label>Padding (dp)</label><input id="s-pad" type="number" class="ctrl-input" value="${st.padding_dp ?? 8}" min="0" max="32"></div>
                    <div class="field-row"><label>Opacidade</label><input id="s-op" type="number" step="0.05" class="ctrl-input" value="${st.opacity ?? 1}" min="0.2" max="1"></div>
                </div>
            `;
            const bind = (id, fn) => document.getElementById(id).oninput = (e) => { fn(e.target.value); renderCanvas(); };
            bind('s-font', v => (wg.typography ||= {}).family = v);
            bind('s-weight', v => (wg.typography ||= {}).weight = parseInt(v) || 700);
            bind('s-size', v => (wg.typography ||= {}).size_sp = parseInt(v) || 24);
            bind('s-bg', v => (wg.style ||= {}).bg = v);
            bind('s-fg', v => (wg.style ||= {}).text_color = v);
            bind('s-bd', v => (wg.style ||= {}).border = v);
            bind('s-rad', v => (wg.style ||= {}).radius_dp = parseInt(v) || 0);
            bind('s-pad', v => (wg.style ||= {}).padding_dp = parseInt(v) || 0);
            bind('s-op', v => (wg.style ||= {}).opacity = parseFloat(v) || 1);
        }
    }

    function renderPageTabs() {
        const wrap = document.getElementById('page-tabs');
        wrap.innerHTML = '';
        pages.forEach((p, idx) => {
            const b = document.createElement('button');
            b.className = 'page-tab' + (idx === currentPageIdx ? ' active' : '');
            b.textContent = p.name;
            b.onclick = () => { currentPageIdx = idx; selectedWidgetId = null; syncViewportControls(); renderAll(); };
            wrap.appendChild(b);
        });
    }

    function syncViewportControls() {
        const vp = curLayout().viewport;
        const sel = document.getElementById('preset-select');
        const customBox = document.getElementById('custom-vp-inputs');
        const known = catalog.viewport_presets.some(p => p.id === vp.preset);
        sel.value = known ? vp.preset : 'custom';
        customBox.style.display = known ? 'none' : 'flex';
        document.getElementById('vp-w').value = vp.width_px;
        document.getElementById('vp-h').value = vp.height_px;
        document.getElementById('vp-dpi').value = vp.dpi;
    }

    function renderAll() {
        renderCatalog();
        renderCanvas();
        renderInspector();
        renderPageTabs();
    }

    async function saveAndSync() {
        const p = curPage();
        p.layout_json.name = p.name;
        p.layout_json.updated_at = new Date().toISOString();
        const body = {
            name: p.name,
            viewport_preset: p.layout_json.viewport.preset,
            layout_json: p.layout_json,
            is_active: true,
        };
        const isUpdate = !!p._remoteId;
        const url = isUpdate ? `${API_URL}/api/dashboards/${p._remoteId}` : `${API_URL}/api/dashboards`;
        try {
            const res = await fetch(url, { method: isUpdate ? 'PUT' : 'POST', headers: authHeaders(), body: JSON.stringify(body) });
            const data = await res.json();
            if (!res.ok) {
                showToast(`Erro ao salvar: ${data.message || data.error || res.status}`, true);
                return;
            }
            p._remoteId = data.id;
            p.layout_json.version = data.version;
            showToast(`Salvo e sincronizado (v${data.version})!`);
        } catch (err) {
            showToast('Falha de conexão com a API.', true);
        }
    }

    function togglePreview() {
        previewMode = !previewMode;
        const btn = document.getElementById('btn-mode');
        btn.textContent = previewMode ? '■ Parar Preview' : '▶ Preview ao Vivo';
        btn.classList.toggle('active', previewMode);
        if (previewMode) {
            previewTimer = setInterval(() => {
                simPhase += 0.25;
                simValues = {
                    PID_010C: 2200 + Math.sin(simPhase) * 1800,
                    PID_010D: 65 + Math.sin(simPhase * 0.6) * 45,
                    PID_0105: 88 + Math.sin(simPhase * 0.2) * 19,
                    PID_010B: 52 + Math.cos(simPhase) * 28,
                    PID_010F: 35 + Math.sin(simPhase * 0.1) * 8,
                    PID_0111: 30 + Math.sin(simPhase) * 25,
                    PID_0104: 45 + Math.sin(simPhase) * 30,
                    PID_010E: 15 + Math.cos(simPhase) * 10,
                    PID_0142: 13.7 + Math.sin(simPhase * 0.3) * 0.3,
                    PID_0106: Math.sin(simPhase * 0.9) * 8,
                    PID_0107: 1.2 + Math.cos(simPhase * 0.15) * 1.5,
                    PID_012F: 62,
                    PID_0152: 27,
                    PID_FUEL_LPH: 4.5 + Math.sin(simPhase) * 2.5,
                    PID_INSTANT_KML: 14 + Math.cos(simPhase * 0.7) * 6,
                    PID_AVG_KML: 12.6,
                };
                for (const w of curLayout().widgets || []) {
                    if (w.type === 'SPARKLINE_CHART') {
                        const arr = (sparkHistory[w.id] ||= []);
                        arr.push(getCurrentValue(w.source_pid));
                        if (arr.length > 24) arr.shift();
                    }
                }
                renderCanvas();
            }, 250);
        } else {
            clearInterval(previewTimer);
            simValues = {};
            renderCanvas();
        }
    }

    async function boot() {
        try {
            const res = await fetch(`${API_URL}/api/dashboards/catalog`);
            if (res.ok) catalog = await res.json();
        } catch {}

        const ps = document.getElementById('preset-select');
        ps.innerHTML = catalog.viewport_presets.map(p => `<option value="${p.id}">${p.label}</option>`).join('') + '<option value="custom">Custom (px / dpi)</option>';

        pages = [makeDefaultPage('Cockpit Studio')];
        try {
            const res = await fetch(`${API_URL}/api/dashboards`, { headers: authHeaders() });
            if (res.ok) {
                const data = await res.json();
                if (data.pages && data.pages.length > 0) {
                    pages = data.pages.map(r => ({ _remoteId: r.id, name: r.name, layout_json: r.layout_json }));
                }
            }
        } catch {}

        // Wire canvas drag-and-drop from PID catalog
        const canvas = document.getElementById('headunit-canvas');
        canvas.ondragover = e => e.preventDefault();
        canvas.ondrop = e => {
            e.preventDefault();
            const raw = e.dataTransfer.getData('text/plain');
            if (!raw) return;
            const p = JSON.parse(raw);
            const rect = canvas.getBoundingClientRect();
            const x = Math.max(0, Math.round(((e.clientX - rect.left) / zoom) / snapSize) * snapSize);
            const y = Math.max(0, Math.round(((e.clientY - rect.top) / zoom) / snapSize) * snapSize);
            pushUndo();
            const nw = {
                id: 'w_' + Date.now(), type: 'KPI_CARD', x_dp: x, y_dp: y, w_dp: 200, h_dp: 120,
                source_pid: p.id, label: p.label, unit: p.unit || '', decimals: 1, min: p.min ?? 0, max: p.max ?? 100,
                thresholds: { ok_color: '#29d3e8', warning_color: '#f6b93b', critical_color: '#f25f5c' },
                typography: { family: 'JetBrains Mono', weight: 700, size_sp: 26, align: 'center', tabular: true },
                style: { bg: '#191f2a', border: '#252d3d', radius_dp: 12, opacity: 1, padding_dp: 10, text_color: '#f1f5f9' }
            };
            curLayout().widgets.push(nw);
            selectedWidgetId = nw.id;
            renderCanvas();
            renderInspector();
        };
        canvas.onclick = () => { selectedWidgetId = null; renderCanvas(); renderInspector(); };

        // Toolbar events
        ps.onchange = (e) => {
            const val = e.target.value;
            const customBox = document.getElementById('custom-vp-inputs');
            if (val === 'custom') {
                customBox.style.display = 'flex';
                curLayout().viewport.preset = 'custom';
            } else {
                customBox.style.display = 'none';
                const p = catalog.viewport_presets.find(x => x.id === val);
                if (p) curLayout().viewport = { preset: p.id, width_px: p.width_px, height_px: p.height_px, dpi: p.dpi, safe_area_dp: 0 };
            }
            renderCanvas();
        };
        ['vp-w', 'vp-h', 'vp-dpi'].forEach(id => {
            document.getElementById(id).oninput = () => {
                curLayout().viewport.width_px = parseInt(document.getElementById('vp-w').value) || 1024;
                curLayout().viewport.height_px = parseInt(document.getElementById('vp-h').value) || 600;
                curLayout().viewport.dpi = parseInt(document.getElementById('vp-dpi').value) || 160;
                renderCanvas();
            };
        });
        document.getElementById('zoom-select').onchange = e => { zoom = parseFloat(e.target.value); renderCanvas(); };
        document.getElementById('btn-grid').onclick = (e) => {
            snapSize = snapSize ? 0 : 16;
            e.target.classList.toggle('active', snapSize > 0);
            canvas.classList.toggle('show-grid', snapSize > 0);
        };
        document.getElementById('btn-mode').onclick = togglePreview;
        document.getElementById('btn-save').onclick = saveAndSync;
        document.getElementById('pid-search').oninput = renderCatalog;
        document.getElementById('btn-undo').onclick = () => {
            if (!undoStack.length) return;
            redoStack.push(JSON.stringify(pages));
            pages = JSON.parse(undoStack.pop());
            renderAll();
        };
        document.getElementById('btn-redo').onclick = () => {
            if (!redoStack.length) return;
            undoStack.push(JSON.stringify(pages));
            pages = JSON.parse(redoStack.pop());
            renderAll();
        };
        document.addEventListener('keydown', e => {
            if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'z') { e.preventDefault(); document.getElementById('btn-undo').click(); }
            if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'y') { e.preventDefault(); document.getElementById('btn-redo').click(); }
        });

        // Inspector tabs
        document.querySelectorAll('.inspector-tab').forEach(tab => {
            tab.onclick = () => {
                document.querySelectorAll('.inspector-tab').forEach(t => t.classList.remove('active'));
                tab.classList.add('active');
                inspectorTab = tab.dataset.tab;
                renderInspector();
            };
        });

        // Page actions
        document.getElementById('btn-add-page').onclick = () => {
            pushUndo();
            pages.push(makeDefaultPage(`Página ${pages.length + 1}`));
            currentPageIdx = pages.length - 1;
            selectedWidgetId = null;
            renderAll();
        };
        document.getElementById('btn-dup-page').onclick = () => {
            pushUndo();
            const copy = JSON.parse(JSON.stringify(curPage()));
            copy._remoteId = null;
            copy.name += ' (Cópia)';
            pages.push(copy);
            currentPageIdx = pages.length - 1;
            renderAll();
        };
        document.getElementById('btn-rename-page').onclick = () => {
            const nn = prompt('Novo nome da página:', curPage().name);
            if (nn && nn.trim()) { curPage().name = nn.trim(); renderPageTabs(); }
        };
        document.getElementById('btn-del-page').onclick = async () => {
            if (pages.length <= 1) { showToast('Mantenha pelo menos 1 página.', true); return; }
            const p = curPage();
            if (p._remoteId) {
                try { await fetch(`${API_URL}/api/dashboards/${p._remoteId}`, { method: 'DELETE', headers: authHeaders() }); } catch {}
            }
            pushUndo();
            pages.splice(currentPageIdx, 1);
            currentPageIdx = Math.max(0, currentPageIdx - 1);
            selectedWidgetId = null;
            renderAll();
        };

        // Export / Import JSON
        document.getElementById('btn-export').onclick = () => {
            const blob = new Blob([JSON.stringify(curLayout(), null, 2)], { type: 'application/json' });
            const a = document.createElement('a');
            a.href = URL.createObjectURL(blob);
            a.download = `${curPage().name.toLowerCase().replace(/\s+/g, '_')}_studio.json`;
            a.click();
        };
        document.getElementById('btn-import').onclick = () => document.getElementById('import-file').click();
        document.getElementById('import-file').onchange = async (e) => {
            const file = e.target.files[0];
            if (!file) return;
            try {
                const json = JSON.parse(await file.text());
                if (json.schema_version !== 1) { showToast('schema_version inválido.', true); return; }
                pushUndo();
                pages.push({ _remoteId: null, name: json.name || file.name.replace('.json', ''), layout_json: json });
                currentPageIdx = pages.length - 1;
                syncViewportControls();
                renderAll();
                showToast('JSON importado!');
            } catch { showToast('JSON inválido.', true); }
        };

        // Formula Modal
        const modal = document.getElementById('formula-modal');
        const exprInput = document.getElementById('f-expr');
        const valMsg = document.getElementById('f-validation');
        document.getElementById('btn-new-formula').onclick = () => {
            document.getElementById('f-pid-chips').innerHTML = catalog.pids.slice(0, 10).map(p => `<span class="chip" data-id="${p.id}">${p.id}</span>`).join('');
            document.querySelectorAll('#f-pid-chips .chip').forEach(ch => ch.onclick = () => {
                exprInput.value = (exprInput.value ? exprInput.value + ' ' : '') + ch.dataset.id;
                exprInput.dispatchEvent(new Event('input'));
            });
            modal.classList.add('open');
        };
        document.getElementById('btn-f-cancel').onclick = () => modal.classList.remove('open');
        exprInput.oninput = () => {
            const r = evalFormulaSafe(exprInput.value, Object.fromEntries(catalog.pids.map(p => [p.id, p.sample_value])));
            if (Number.isFinite(r)) {
                valMsg.className = 'validation-ok';
                valMsg.textContent = `✓ Válida • Resultado com valores de teste: ${r.toFixed(2)}`;
            } else {
                valMsg.className = 'validation-err';
                valMsg.textContent = '✗ Fórmula inválida';
            }
        };
        document.getElementById('btn-f-save').onclick = () => {
            const id = (document.getElementById('f-id').value || '').trim().toUpperCase();
            const label = (document.getElementById('f-label').value || id).trim();
            const unit = (document.getElementById('f-unit').value || '').trim();
            const formula = exprInput.value.trim();
            if (!id.startsWith('CALC_')) { showToast('ID deve começar com CALC_', true); return; }
            if (!Number.isFinite(evalFormulaSafe(formula, Object.fromEntries(catalog.pids.map(p => [p.id, p.sample_value]))))) {
                showToast('Corrija a fórmula antes de salvar.', true); return;
            }
            pushUndo();
            (curLayout().calculated_fields ||= []).push({ id, label, formula, unit, decimals: parseInt(document.getElementById('f-dec').value) || 2 });
            modal.classList.remove('open');
            renderCatalog();
            showToast(`Fórmula ${id} adicionada!`);
        };

        syncViewportControls();
        renderAll();
    }

    boot();
})();

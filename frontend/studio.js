/* Ferrum Dashboard Studio — Logic (DPI-aware WYSIWYG editor + live preview + sync) */
(() => {
    const API_URL = (location.hostname === 'localhost' || location.hostname === '127.0.0.1' || location.protocol === 'file:')
        ? 'https://node0.jerffmar.com'
        : location.origin;

    const FALLBACK_CATALOG = {
        viewport_presets: [
            { id: '1024x600@160', label: '1024×600 @ 160dpi (mdpi)', width_px: 1024, height_px: 600, dpi: 160 },
            { id: '1280x720@240', label: '1280×720 @ 240dpi (hdpi)', width_px: 1280, height_px: 720, dpi: 240 },
            { id: '1280x800@160', label: '1280×800 @ 160dpi', width_px: 1280, height_px: 800, dpi: 160 },
            { id: '1920x720@240', label: '1920×720 @ 240dpi (ultrawide)', width_px: 1920, height_px: 720, dpi: 240 },
        ],
        vehicle_presets: [
            { id: 'all', label: 'Todos os PIDs (Catálogo Completo)', protocol: 'Universal', maf_strategy: 'Todos', supported_pids: ['*'] },
            { id: 'renault-d4d', label: 'Renault/Dacia 1.0 16V D4D (Sandero/Logan/Clio)', protocol: 'CAN 11b / KWP2000', maf_strategy: 'Speed-Density (MAP+IAT)', supported_pids: ['PID_010C','PID_010D','PID_0105','PID_010B','PID_010F','PID_0111','PID_0104','PID_010E','PID_0142','PID_0106','PID_0107','PID_0114','PID_0115','PID_0152','PID_INJ_PULSE_MS','PID_FUEL_LPH','PID_INSTANT_KML','PID_AVG_KML','PID_TRIP_DIST','PID_ENGINE_TIME','PID_ACCEL_0_100'] },
            { id: 'renault-k7m', label: 'Renault/Dacia 1.6 8V K7M (Sirius 32 / EMS3132)', protocol: 'KWP2000 Fast (ATSP5)', maf_strategy: 'Speed-Density (MAP+IAT)', supported_pids: ['PID_010C','PID_010D','PID_0105','PID_010B','PID_010F','PID_0111','PID_0104','PID_010E','PID_0142','PID_0106','PID_0107','PID_0114','PID_0115','PID_0152','PID_INJ_PULSE_MS','PID_FUEL_LPH','PID_INSTANT_KML','PID_AVG_KML','PID_TRIP_DIST','PID_ENGINE_TIME','PID_ACCEL_0_100'] },
            { id: 'renault-b4d', label: 'Renault/Dacia B4D 1.0 SCe / H4M 1.6 SCe / TCe (CAN)', protocol: 'CAN 11b/29b', maf_strategy: 'Speed-Density (MAP+IAT)', supported_pids: ['PID_010C','PID_010D','PID_0105','PID_010B','PID_010F','PID_0111','PID_0104','PID_010E','PID_0142','PID_0146','PID_0106','PID_0107','PID_0114','PID_0115','PID_012F','PID_0152','PID_BOOST_KPA','PID_FUEL_LPH','PID_INSTANT_KML','PID_AVG_KML','PID_TRIP_DIST','PID_ENGINE_TIME','PID_ACCEL_0_100'] },
            { id: 'vag-kline', label: 'VW/Audi K-Line (EA111 / ME7.5 / IAW 4BV-4GV)', protocol: 'KWP2000 / ISO 9141', maf_strategy: 'Speed-Density (MAP+IAT)', supported_pids: ['PID_010C','PID_010D','PID_0105','PID_010B','PID_010F','PID_0111','PID_0104','PID_010E','PID_0142','PID_0106','PID_0107','PID_0114','PID_0115','PID_0152','PID_FUEL_LPH','PID_INSTANT_KML','PID_AVG_KML','PID_TRIP_DIST','PID_ENGINE_TIME','PID_ACCEL_0_100'] },
            { id: 'vag-uds', label: 'VW/Audi/Skoda MQB UDS (EA211 TSI / EA888)', protocol: 'CAN 11b UDS', maf_strategy: 'MAF Físico + MAP', supported_pids: ['PID_010C','PID_010D','PID_0105','PID_010B','PID_010F','PID_0111','PID_0104','PID_010E','PID_0110','PID_0142','PID_0146','PID_0106','PID_0107','PID_0114','PID_0115','PID_012F','PID_0152','PID_BOOST_KPA','PID_FUEL_LPH','PID_INSTANT_KML','PID_AVG_KML','PID_TRIP_DIST','PID_ENGINE_TIME','PID_ACCEL_0_100'] },
            { id: 'fiat-stellantis', label: 'Fiat/Jeep/Ram Stellantis (Fire / Firefly / T200-T270)', protocol: 'CAN 29b/11b', maf_strategy: 'Speed-Density (MAP+IAT)', supported_pids: ['PID_010C','PID_010D','PID_0105','PID_010B','PID_010F','PID_0111','PID_0104','PID_010E','PID_0142','PID_0146','PID_0106','PID_0107','PID_0114','PID_0115','PID_012F','PID_0152','PID_BOOST_KPA','PID_FUEL_LPH','PID_INSTANT_KML','PID_AVG_KML','PID_TRIP_DIST','PID_ENGINE_TIME','PID_ACCEL_0_100'] },
            { id: 'psa', label: 'Peugeot/Citroën PSA (TU5 / EC5 / PureTech / THP)', protocol: 'CAN 11b / KWP2000', maf_strategy: 'Speed-Density (MAP+IAT)', supported_pids: ['PID_010C','PID_010D','PID_0105','PID_010B','PID_010F','PID_0111','PID_0104','PID_010E','PID_0142','PID_0146','PID_0106','PID_0107','PID_0114','PID_0115','PID_012F','PID_0152','PID_BOOST_KPA','PID_FUEL_LPH','PID_INSTANT_KML','PID_AVG_KML','PID_TRIP_DIST','PID_ENGINE_TIME','PID_ACCEL_0_100'] },
            { id: 'gm', label: 'GM/Chevrolet (Multec / ACDelco E83 / CSS Prime Turbo)', protocol: 'GMLAN CAN / K-Line', maf_strategy: 'MAF Físico / MAP', supported_pids: ['PID_010C','PID_010D','PID_0105','PID_010B','PID_010F','PID_0111','PID_0104','PID_010E','PID_0110','PID_0142','PID_0146','PID_0106','PID_0107','PID_0114','PID_0115','PID_012F','PID_0152','PID_BOOST_KPA','PID_FUEL_LPH','PID_INSTANT_KML','PID_AVG_KML','PID_TRIP_DIST','PID_ENGINE_TIME','PID_ACCEL_0_100'] },
            { id: 'ford', label: 'Ford (Zetec Rocam / Sigma / Dragon / EcoBoost)', protocol: 'CAN 11b / J1850 PWM', maf_strategy: 'MAF Físico (01 10)', supported_pids: ['PID_010C','PID_010D','PID_0105','PID_010B','PID_010F','PID_0111','PID_0104','PID_010E','PID_0110','PID_0142','PID_0146','PID_0106','PID_0107','PID_0114','PID_0115','PID_012F','PID_0152','PID_BOOST_KPA','PID_FUEL_LPH','PID_INSTANT_KML','PID_AVG_KML','PID_TRIP_DIST','PID_ENGINE_TIME','PID_ACCEL_0_100'] },
            { id: 'toyota', label: 'Toyota/Lexus (Corolla / Etios / Yaris / Hilux)', protocol: 'CAN 11b / ISO 9141', maf_strategy: 'MAF Físico (01 10)', supported_pids: ['PID_010C','PID_010D','PID_0105','PID_010B','PID_010F','PID_0111','PID_0104','PID_010E','PID_0110','PID_0142','PID_0146','PID_0106','PID_0107','PID_0114','PID_0115','PID_012F','PID_0152','PID_BOOST_KPA','PID_FUEL_LPH','PID_INSTANT_KML','PID_AVG_KML','PID_TRIP_DIST','PID_ENGINE_TIME','PID_ACCEL_0_100'] },
            { id: 'honda-29bit', label: 'Honda PGM-FI CAN 29-bit (Civic / Fit / City / HR-V)', protocol: 'CAN 29b', maf_strategy: 'MAF Físico / MAP', supported_pids: ['PID_010C','PID_010D','PID_0105','PID_010B','PID_010F','PID_0111','PID_0104','PID_010E','PID_0110','PID_0142','PID_0146','PID_0106','PID_0107','PID_0114','PID_0115','PID_012F','PID_0152','PID_BOOST_KPA','PID_FUEL_LPH','PID_INSTANT_KML','PID_AVG_KML','PID_TRIP_DIST','PID_ENGINE_TIME','PID_ACCEL_0_100'] },
            { id: 'hyundai-kia', label: 'Hyundai/Kia (HB20 / Creta / Kappa TGDI / Gamma)', protocol: 'CAN 11b UDS', maf_strategy: 'Speed-Density (MAP+IAT)', supported_pids: ['PID_010C','PID_010D','PID_0105','PID_010B','PID_010F','PID_0111','PID_0104','PID_010E','PID_0142','PID_0146','PID_0106','PID_0107','PID_0114','PID_0115','PID_012F','PID_0152','PID_BOOST_KPA','PID_FUEL_LPH','PID_INSTANT_KML','PID_AVG_KML','PID_TRIP_DIST','PID_ENGINE_TIME','PID_ACCEL_0_100'] },
            { id: 'nissan', label: 'Nissan Consult-III+ (March / Versa / Kicks / Sentra)', protocol: 'CAN 11b', maf_strategy: 'MAF Físico (01 10)', supported_pids: ['PID_010C','PID_010D','PID_0105','PID_010B','PID_010F','PID_0111','PID_0104','PID_010E','PID_0110','PID_0142','PID_0146','PID_0106','PID_0107','PID_0114','PID_0115','PID_012F','PID_0152','PID_BOOST_KPA','PID_FUEL_LPH','PID_INSTANT_KML','PID_AVG_KML','PID_TRIP_DIST','PID_ENGINE_TIME','PID_ACCEL_0_100'] },
            { id: 'ev-bms', label: 'EV/PHEV BMS Forense (VW MEB / BYD / E-GMP / E-Tech)', protocol: 'CAN UDS (0x7E4/0x7EC)', maf_strategy: 'BMS Elétrico', supported_pids: ['PID_010D','PID_0142','PID_0146','PID_EV_SOH','PID_EV_SOC','PID_EV_MIN_CELL_MV','PID_EV_MAX_CELL_MV','PID_EV_CELL_DELTA_MV','PID_TRIP_DIST','PID_ACCEL_0_100'] },
            { id: 'generic-auto', label: 'Universal OBD-II / EOBD (SAE J1979 Padrão)', protocol: 'Auto-Negociação', maf_strategy: 'Auto (MAF ou MAP)', supported_pids: ['PID_010C','PID_010D','PID_0105','PID_010B','PID_010F','PID_0111','PID_0104','PID_010E','PID_0110','PID_0142','PID_0146','PID_0106','PID_0107','PID_0114','PID_0115','PID_012F','PID_0152','PID_FUEL_LPH','PID_INSTANT_KML','PID_AVG_KML','PID_TRIP_DIST','PID_ENGINE_TIME','PID_ACCEL_0_100'] },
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
            { id: 'PID_0110', category: 'Motor', label: 'Fluxo de Ar (MAF)', unit: 'g/s', min: 0, max: 100, sample_value: 7.8 },
            { id: 'PID_0142', category: 'Motor', label: 'Tensão Bateria', unit: 'V', min: 10, max: 16, sample_value: 13.8 },
            { id: 'PID_0146', category: 'Motor', label: 'Temp. Ambiente', unit: '°C', min: -20, max: 60, sample_value: 27 },
            { id: 'PID_BOOST_KPA', category: 'Motor', label: 'Pressão Turbo (Boost)', unit: 'kPa', min: -100, max: 200, sample_value: 42 },
            { id: 'PID_0106', category: 'Combustível', label: 'STFT Curto', unit: '%', min: -25, max: 25, sample_value: 1.6 },
            { id: 'PID_0107', category: 'Combustível', label: 'LTFT Longo', unit: '%', min: -25, max: 25, sample_value: 0.8 },
            { id: 'PID_012F', category: 'Combustível', label: 'Nível Combustível', unit: '%', min: 0, max: 100, sample_value: 62 },
            { id: 'PID_0152', category: 'Combustível', label: 'Etanol Est.', unit: '%', min: 0, max: 100, sample_value: 27 },
            { id: 'PID_0114', category: 'Catalisador', label: 'Sonda Lambda B1S1 (Pré)', unit: 'V', min: 0, max: 1.2, sample_value: 0.48 },
            { id: 'PID_0115', category: 'Catalisador', label: 'Sonda Lambda B1S2 (Pós)', unit: 'V', min: 0, max: 1.2, sample_value: 0.66 },
            { id: 'PID_INJ_PULSE_MS', category: 'OEM / Injeção', label: 'Tempo de Injeção (OEM)', unit: 'ms', min: 0, max: 30, sample_value: 3.4 },
            { id: 'PID_FUEL_LPH', category: 'Sensores Virtuais', label: 'Vazão Combustível', unit: 'L/h', min: 0, max: 20, sample_value: 4.2 },
            { id: 'PID_INSTANT_KML', category: 'Sensores Virtuais', label: 'Consumo Inst.', unit: 'km/L', min: 0, max: 30, sample_value: 14.8 },
            { id: 'PID_AVG_KML', category: 'Sensores Virtuais', label: 'Consumo Médio', unit: 'km/L', min: 0, max: 30, sample_value: 12.6 },
            { id: 'PID_TRIP_DIST', category: 'Sensores Virtuais', label: 'Distância Viagem', unit: 'km', min: 0, max: 500, sample_value: 18.4 },
            { id: 'PID_ENGINE_TIME', category: 'Sensores Virtuais', label: 'Tempo Motor Ligado', unit: 's', min: 0, max: 7200, sample_value: 1420 },
            { id: 'PID_ACCEL_0_100', category: 'Sensores Virtuais', label: 'Aceleração 0–100', unit: 's', min: 0, max: 30, sample_value: 11.8 },
            { id: 'PID_EV_SOH', category: 'EV / BMS', label: 'Saúde Bateria HV (SoH)', unit: '%', min: 0, max: 100, sample_value: 96.4 },
            { id: 'PID_EV_SOC', category: 'EV / BMS', label: 'Carga Bateria HV (SoC)', unit: '%', min: 0, max: 100, sample_value: 78.5 },
            { id: 'PID_EV_MIN_CELL_MV', category: 'EV / BMS', label: 'Célula Mínima HV', unit: 'mV', min: 2500, max: 4300, sample_value: 3912 },
            { id: 'PID_EV_MAX_CELL_MV', category: 'EV / BMS', label: 'Célula Máxima HV', unit: 'mV', min: 2500, max: 4300, sample_value: 3924 },
            { id: 'PID_EV_CELL_DELTA_MV', category: 'EV / BMS', label: 'Delta Células HV', unit: 'mV', min: 0, max: 200, sample_value: 12 },
        ]
    };

    const FONT_FAMILIES = ['Roboto', 'JetBrains Mono', 'Orbitron', 'Inter', 'Barlow Condensed'];
    const WIDGET_TYPES = ['KPI_CARD', 'RADIAL_GAUGE', 'LINEAR_BAR', 'SPARKLINE_CHART', 'STATUS_BADGE', 'ACTION_STEPPER'];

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
    let simSource = 'synthetic';
    let simPaused = false;
    let simSpeed = 5;
    let simVehicles = [];
    let simTrips = [];
    let tripFrames = [];
    let tripCursor = 0;
    let tripLoopTimer = null;
    let sparkHistory = {};
    let undoStack = [];
    let redoStack = [];
    let clipboardWidget = null;
    let clipboardStyle = null;
    let ctxClickPos = { x: 32, y: 32 };
    let selectedVehiclePreset = localStorage.getItem('ferrum_studio_vehicle_preset') || 'all';

    function mergeCatalog(remote) {
        const pidMap = new Map();
        for (const p of FALLBACK_CATALOG.pids) pidMap.set(p.id, p);
        for (const p of (remote?.pids || [])) pidMap.set(p.id, { ...(pidMap.get(p.id) || {}), ...p });
        const vPresets = (remote?.vehicle_presets && remote.vehicle_presets.length > 0)
            ? remote.vehicle_presets
            : FALLBACK_CATALOG.vehicle_presets;
        const vpPresets = (remote?.viewport_presets && remote.viewport_presets.length > 0)
            ? remote.viewport_presets
            : FALLBACK_CATALOG.viewport_presets;
        return {
            ...FALLBACK_CATALOG,
            ...(remote || {}),
            viewport_presets: vpPresets,
            vehicle_presets: vPresets,
            pids: Array.from(pidMap.values()),
        };
    }

    function getActiveVehiclePreset() {
        const list = catalog.vehicle_presets || FALLBACK_CATALOG.vehicle_presets;
        return list.find(v => v.id === selectedVehiclePreset) || list[0];
    }

    function getSupportedPidsForVehicle() {
        const preset = getActiveVehiclePreset();
        const sup = preset?.supported_pids || ['*'];
        if (sup.includes('*')) return catalog.pids;
        const set = new Set(sup);
        return catalog.pids.filter(p => set.has(p.id));
    }

    function isPidSupportedByVehicle(sourceId) {
        if (!sourceId || sourceId.startsWith('CALC_') || sourceId.startsWith('ACTION_')) return true;
        const preset = getActiveVehiclePreset();
        const sup = preset?.supported_pids || ['*'];
        return sup.includes('*') || sup.includes(sourceId);
    }

    function renderVehiclePresetSelector() {
        const sel = document.getElementById('vehicle-preset-select');
        const meta = document.getElementById('vehicle-preset-meta');
        if (!sel) return;
        const list = catalog.vehicle_presets || FALLBACK_CATALOG.vehicle_presets;
        if (!list.some(v => v.id === selectedVehiclePreset)) selectedVehiclePreset = list[0].id;
        sel.innerHTML = list.map(v => `<option value="${v.id}">${v.label}</option>`).join('');
        sel.value = selectedVehiclePreset;
        if (meta) {
            const preset = getActiveVehiclePreset();
            const count = getSupportedPidsForVehicle().length;
            meta.textContent = `${preset.protocol} • ${preset.maf_strategy} • ${count} PIDs`;
        }
    }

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

    function mkW(id, type, x, y, w, h, src, label, unit, dec, min, max, warn, crit, okCol = '#29d3e8', sizeSp = 24, family = 'JetBrains Mono') {
        return {
            id, type, x_dp: x, y_dp: y, w_dp: w, h_dp: h,
            source_pid: src, label, unit, decimals: dec, min, max,
            thresholds: { warning: warn, critical: crit, ok_color: okCol, warning_color: '#f6b93b', critical_color: '#f25f5c' },
            typography: { family, weight: 700, size_sp: sizeSp, align: 'center', tabular: true },
            style: { bg: '#191f2a', border: '#252d3d', radius_dp: 12, opacity: 1, padding_dp: 8, text_color: '#f1f5f9' }
        };
    }

    function buildPresetPage(presetKey) {
        const base = (name, widgets, calcs = []) => ({
            _remoteId: null,
            name,
            layout_json: {
                schema_version: 1,
                name,
                order: pages.length,
                version: 1,
                updated_at: new Date().toISOString(),
                background_color: '#0f1319',
                grid_columns: 12,
                grid_rows: 8,
                viewport: { preset: '1024x600@160', width_px: 1024, height_px: 600, dpi: 160, safe_area_dp: 0 },
                calculated_fields: calcs,
                widgets
            }
        });

        if (presetKey === 'conducao') {
            return base('Condução', [
                mkW('w_rpm', 'RADIAL_GAUGE', 24, 24, 312, 264, 'PID_010C', 'RPM', 'rpm', 0, 0, 7000, 5000, 6200, '#29d3e8', 28),
                mkW('w_spd', 'RADIAL_GAUGE', 356, 24, 312, 264, 'PID_010D', 'Velocidade', 'km/h', 0, 0, 200, 110, 140, '#3dd68c', 28, 'Orbitron'),
                mkW('w_ect', 'RADIAL_GAUGE', 688, 24, 312, 264, 'PID_0105', 'Temp. Motor', '°C', 0, 20, 120, 95, 105, '#3dd68c', 26),
                mkW('w_inst', 'KPI_CARD', 24, 312, 312, 264, 'PID_INSTANT_KML', 'Consumo Inst.', 'km/L', 1, 0, 30, 8, 5, '#29d3e8', 36),
                mkW('w_avg', 'KPI_CARD', 356, 312, 312, 264, 'PID_AVG_KML', 'Consumo Médio', 'km/L', 1, 0, 30, 8, 5, '#3dd68c', 36),
                mkW('w_volt', 'KPI_CARD', 688, 312, 312, 264, 'PID_0142', 'Tensão Bateria', 'V', 1, 10, 16, 12.2, 11.8, '#a688fa', 34),
            ]);
        }
        if (presetKey === 'consumo') {
            return base('Consumo', [
                mkW('w_lph', 'RADIAL_GAUGE', 24, 24, 312, 264, 'PID_FUEL_LPH', 'Vazão', 'L/h', 2, 0, 20, 10, 15, '#29d3e8', 26),
                mkW('w_inst', 'RADIAL_GAUGE', 356, 24, 312, 264, 'PID_INSTANT_KML', 'Consumo Inst.', 'km/L', 1, 0, 30, 8, 5, '#3dd68c', 26),
                mkW('w_avg', 'RADIAL_GAUGE', 688, 24, 312, 264, 'PID_AVG_KML', 'Consumo Médio', 'km/L', 1, 0, 30, 8, 5, '#3dd68c', 26),
                mkW('w_eth', 'LINEAR_BAR', 24, 312, 312, 264, 'PID_0152', 'Etanol Est.', '%', 0, 0, 100, 85, 95, '#a688fa', 28),
                mkW('w_stft', 'SPARKLINE_CHART', 356, 312, 312, 264, 'PID_0106', 'STFT Curto', '%', 1, -25, 25, 10, 15, '#f6b93b', 22),
                mkW('w_ltft', 'KPI_CARD', 688, 312, 312, 264, 'PID_0107', 'LTFT Longo', '%', 1, -25, 25, 10, 15, '#29d3e8', 32),
            ]);
        }
        if (presetKey === 'motor') {
            return base('Motor', [
                mkW('w_map', 'RADIAL_GAUGE', 24, 24, 312, 264, 'PID_010B', 'MAP (Admissão)', 'kPa', 0, 10, 120, 90, 105, '#29d3e8', 26),
                mkW('w_tps', 'LINEAR_BAR', 356, 24, 312, 264, 'PID_0111', 'Borboleta (TPS)', '%', 0, 0, 100, 85, 95, '#3dd68c', 26),
                mkW('w_load', 'LINEAR_BAR', 688, 24, 312, 264, 'PID_0104', 'Carga Motor', '%', 0, 0, 100, 85, 95, '#f6b93b', 26),
                mkW('w_iat', 'KPI_CARD', 24, 312, 312, 264, 'PID_010F', 'Temp. Admissão', '°C', 0, -10, 80, 55, 65, '#29d3e8', 34),
                mkW('w_ign', 'KPI_CARD', 356, 312, 312, 264, 'PID_010E', 'Avanço Ignição', '°', 1, -10, 45, 35, 40, '#a688fa', 34),
                mkW('w_ect', 'SPARKLINE_CHART', 688, 312, 312, 264, 'PID_0105', 'Temp. Motor', '°C', 0, 20, 120, 95, 105, '#3dd68c', 22),
            ]);
        }
        if (presetKey === 'corrida') {
            // 5 columns: 4x 184dp + central 240dp (~1/4 of 1024dp), 16dp outer margins + 12dp gaps
            const c1 = 16, c2 = 204, c3 = 392, c4 = 644, c5 = 832;
            const cw = 180, mw = 244;
            return base('Corrida', [
                mkW('w_c1_1', 'KPI_CARD', c1, 16, cw, 178, 'PID_FUEL_LPH', 'KM Cost', 'R$/km', 2, 0, 5, 1.5, 2.5, '#f6b93b', 24),
                mkW('w_c1_2', 'KPI_CARD', c1, 208, cw, 178, 'PID_AVG_KML', 'Meta (R$)', 'R$', 0, 0, 500, 400, 480, '#29d3e8', 24),
                mkW('w_c1_3', 'KPI_CARD', c1, 400, cw, 184, 'PID_FUEL_LPH', 'Fuel Used', 'L', 2, 0, 50, 35, 45, '#a688fa', 24),

                mkW('w_c2_1', 'KPI_CARD', c2, 16, cw, 178, 'PID_INSTANT_KML', 'KM Price', 'R$/km', 2, 0, 10, 5, 8, '#3dd68c', 24),
                mkW('w_c2_2', 'KPI_CARD', c2, 208, cw, 178, 'PID_AVG_KML', 'KM Meta', 'R$/km', 2, 0, 10, 5, 8, '#29d3e8', 24),
                mkW('w_c2_3', 'KPI_CARD', c2, 400, cw, 184, 'PID_FUEL_LPH', 'Fuel Price', 'R$', 2, 0, 300, 200, 260, '#f6b93b', 24),

                mkW('w_c3_1', 'RADIAL_GAUGE', c3, 16, mw, 280, 'PID_INSTANT_KML', 'Consumo Inst.', 'km/L', 1, 0, 30, 8, 5, '#3dd68c', 30, 'Orbitron'),
                { ...mkW('w_c3_2', 'ACTION_STEPPER', c3, 308, mw, 134, 'ACTION_REVENUE', 'Revenue', 'R$', 0, 0, 1000, 800, 950, '#29d3e8', 24), value: 150, step: 1, action_target: 'REVENUE' },
                { ...mkW('w_c3_3', 'ACTION_STEPPER', c3, 454, mw, 130, 'ACTION_FUEL_PRICE', 'Combustível', 'R$/L', 2, 0, 10, 6.5, 8, '#f6b93b', 24), value: 5.99, step: 0.1, action_target: 'FUEL_PRICE' },

                mkW('w_c4_1', 'RADIAL_GAUGE', c4, 16, cw, 178, 'PID_AVG_KML', 'Cons. Hoje', 'km/L', 1, 0, 30, 8, 5, '#3dd68c', 20),
                mkW('w_c4_2', 'KPI_CARD', c4, 208, cw, 178, 'PID_010D', 'Distância', 'km', 1, 0, 500, 300, 450, '#29d3e8', 24),
                mkW('w_c4_3', 'KPI_CARD', c4, 400, cw, 184, 'PID_010D', 'Vel. Média', 'km/h', 0, 0, 150, 100, 120, '#a688fa', 24),

                mkW('w_c5_1', 'RADIAL_GAUGE', c5, 16, cw, 178, 'PID_AVG_KML', 'Cons. Sem.', 'km/L', 1, 0, 30, 8, 5, '#3dd68c', 20),
                mkW('w_c5_2', 'KPI_CARD', c5, 208, cw, 178, 'PID_010C', 'Tempo Dir.', 'min', 0, 0, 600, 360, 480, '#29d3e8', 24),
                mkW('w_c5_3', 'RADIAL_GAUGE', c5, 400, cw, 184, 'PID_0105', 'Temp. Motor', '°C', 0, 20, 120, 95, 105, '#3dd68c', 22),
            ]);
        }
        return base('Em Branco', []);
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
        if (previewMode && simSource === 'trip' && tripFrames.length > 0) {
            const values = { ...simValues };
            for (const cf of curLayout().calculated_fields || []) {
                values[cf.id] = evalFormulaSafe(cf.formula, values);
            }
            const v = values[sourceId];
            return Number.isFinite(v) ? v : NaN;
        }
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

        const actTitle = document.createElement('div');
        actTitle.className = 'cat-title';
        actTitle.textContent = 'Controles / Ações';
        calcWrap.appendChild(actTitle);
        const actItem = document.createElement('div');
        actItem.className = 'pid-item';
        actItem.draggable = true;
        actItem.innerHTML = '<div><strong>Botões de Ação (+ / −)</strong><span>ACTION_STEPPER</span></div><span class="pid-unit">±</span>';
        actItem.ondragstart = e => e.dataTransfer.setData('text/plain', JSON.stringify({
            id: 'ACTION_MANUAL', label: 'Ajuste Manual', unit: 'R$', min: 0, max: 1000,
            widgetType: 'ACTION_STEPPER', step: 1, value: 0, decimals: 0
        }));
        calcWrap.appendChild(actItem);

        const wrap = document.getElementById('pid-catalog-list');
        wrap.innerHTML = '';
        const supportedPids = getSupportedPidsForVehicle();
        const byCat = {};
        for (const p of supportedPids) {
            if (q && !p.label.toLowerCase().includes(q) && !p.id.toLowerCase().includes(q)) continue;
            (byCat[p.category] ||= []).push(p);
        }
        const entries = Object.entries(byCat);
        if (!entries.length) {
            wrap.innerHTML = '<p style="color:var(--text-3);font-size:11px;padding:6px 2px;">Nenhum PID suportado corresponde à busca.</p>';
            return;
        }
        for (const [cat, items] of entries) {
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
        const valSp = typo.size_sp ?? 24;
        const labelSp = typo.label_size_sp ?? 11;
        const unitSp = typo.unit_size_sp ?? 11;
        const fontCss = `font-family:'${typo.family || 'Inter'}',sans-serif;font-weight:${typo.weight || 700};font-size:${valSp}px;color:${style.text_color || '#f1f5f9'};text-align:${typo.align || 'center'};`;
        const norm = Number.isFinite(val)
            ? Math.max(0, Math.min(1, (val - (w.min ?? 0)) / Math.max(0.001, (w.max ?? 100) - (w.min ?? 0))))
            : 0;

        if (w.type === 'RADIAL_GAUGE') {
            const gaugeScale = style.gauge_scale_pct ?? 82;
            const strokeW = style.stroke_width_dp ?? 9;
            const r = 42, circ = 2 * Math.PI * r, arc = circ * 0.75, off = arc * (1 - norm);
            return `
                <div style="font-size:${labelSp}px;color:#8490a3;margin-bottom:2px;">${w.label}</div>
                <svg viewBox="0 0 110 100" style="width:${gaugeScale}%;max-height:${gaugeScale}%;">
                    <circle cx="55" cy="55" r="${r}" fill="none" stroke="#273040" stroke-width="${strokeW}" stroke-linecap="round"
                        stroke-dasharray="${arc} ${circ}" transform="rotate(135 55 55)"/>
                    <circle cx="55" cy="55" r="${r}" fill="none" stroke="${accent}" stroke-width="${strokeW}" stroke-linecap="round"
                        stroke-dasharray="${arc} ${circ}" stroke-dashoffset="${off}" transform="rotate(135 55 55)"/>
                    <text x="55" y="59" text-anchor="middle" fill="${style.text_color || '#f1f5f9'}" style="font-family:'${typo.family || 'JetBrains Mono'}',sans-serif;font-weight:${typo.weight || 700};font-size:${valSp}px;">${valText}</text>
                    <text x="55" y="75" text-anchor="middle" fill="${accent}" style="font-size:${unitSp}px;font-weight:700;">${w.unit || ''}</text>
                </svg>`;
        }
        if (w.type === 'LINEAR_BAR') {
            const barH = style.bar_height_dp ?? 12;
            const barW = style.bar_width_pct ?? 100;
            return `
                <div style="width:100%;display:flex;justify-content:space-between;align-items:baseline;margin-bottom:6px;">
                    <span style="font-size:${labelSp}px;color:#8490a3;">${w.label}</span>
                    <span class="tnum" style="${fontCss}font-size:${valSp}px;color:${accent};">${valText} <small style="font-size:${unitSp}px;">${w.unit || ''}</small></span>
                </div>
                <div style="width:${barW}%;height:${barH}px;border-radius:99px;background:#273040;overflow:hidden;">
                    <div style="width:${(norm * 100).toFixed(1)}%;height:100%;background:${accent};border-radius:99px;"></div>
                </div>`;
        }
        if (w.type === 'SPARKLINE_CHART') {
            const lineW = style.line_width_dp ?? 2.2;
            const chartH = style.chart_height_pct ?? 70;
            const hist = sparkHistory[w.id] || [Number.isFinite(val) ? val : (w.min ?? 0), Number.isFinite(val) ? val : (w.min ?? 0)];
            const pts = hist.map((v, i) => {
                const sv = Number.isFinite(v) ? v : (w.min ?? 0);
                const px = (i / Math.max(1, hist.length - 1)) * 100;
                const py = 38 - Math.max(0, Math.min(1, (sv - (w.min ?? 0)) / Math.max(0.001, (w.max ?? 100) - (w.min ?? 0)))) * 34;
                return `${px.toFixed(1)},${py.toFixed(1)}`;
            }).join(' ');
            return `
                <div style="width:100%;display:flex;justify-content:space-between;align-items:baseline;">
                    <span style="font-size:${labelSp}px;color:#8490a3;">${w.label}</span>
                    <strong class="tnum" style="color:${accent};font-size:${valSp}px;">${valText} <small style="font-size:${unitSp}px;">${w.unit || ''}</small></strong>
                </div>
                <svg viewBox="0 0 100 40" preserveAspectRatio="none" style="width:100%;height:${chartH}%;margin-top:4px;">
                    <polyline fill="none" stroke="${accent}" stroke-width="${lineW}" points="${pts}"/>
                </svg>`;
        }
        if (w.type === 'STATUS_BADGE') {
            const padX = style.badge_pad_x_dp ?? 14;
            const padY = style.badge_pad_y_dp ?? 6;
            return `<div style="padding:${padY}px ${padX}px;border-radius:99px;background:${accent}33;border:1px solid ${accent};color:${accent};font-weight:800;"><span style="font-size:${labelSp}px;">${w.label}: </span><span style="font-size:${valSp}px;">${valText}</span><span style="font-size:${unitSp}px;"> ${w.unit || ''}</span></div>`;
        }
        if (w.type === 'ACTION_STEPPER') {
            const btnSize = style.button_size_dp ?? 32;
            const btnRadius = style.button_radius_dp ?? 8;
            const btnFont = Math.max(12, Math.round(btnSize * 0.56));
            const stepVal = Number.isFinite(Number(w.value)) ? Number(w.value) : (Number.isFinite(val) ? val : 0);
            const stepText = stepVal.toFixed(dec);
            return `
                <div style="font-size:${labelSp}px;color:#8490a3;">${w.label}</div>
                <div class="stepper-row">
                    <button type="button" class="stepper-btn" data-step-dir="-1" title="Diminuir" style="width:${btnSize}px;height:${btnSize}px;border-radius:${btnRadius}px;font-size:${btnFont}px;">−</button>
                    <div class="stepper-val tnum" style="${fontCss}color:${accent};">${stepText}</div>
                    <button type="button" class="stepper-btn" data-step-dir="1" title="Aumentar" style="width:${btnSize}px;height:${btnSize}px;border-radius:${btnRadius}px;font-size:${btnFont}px;">+</button>
                </div>
                <div style="font-size:${unitSp}px;color:#8490a3;margin-top:2px;">${w.unit || ''} • ±${w.step ?? 1}</div>`;
        }
        const gapDp = style.gap_dp ?? 4;
        return `
            <div style="font-size:${labelSp}px;color:#8490a3;margin-bottom:${gapDp}px;">${w.label}</div>
            <div class="tnum" style="${fontCss}color:${accent};">${valText}</div>
            <div style="font-size:${unitSp}px;color:#cbd5e1;margin-top:${gapDp}px;">${w.unit || ''}</div>`;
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
            el.style.borderWidth = `${wg.style?.border_width_dp ?? 1}px`;
            el.style.borderRadius = `${wg.style?.radius_dp ?? 12}px`;
            el.style.opacity = wg.style?.opacity ?? 1;
            el.style.padding = `${wg.style?.padding_dp ?? 8}px`;

            const val = getCurrentValue(wg.source_pid);
            const accent = thresholdColor(wg, val);
            const warnHtml = (wg.typography?.size_sp ?? 16) < 12 ? '<span class="w-warn">&lt;12sp</span>' : '';
            const nsHtml = !isPidSupportedByVehicle(wg.source_pid)
                ? '<span class="w-warn w-warn-ns" title="PID não suportado no preset de veículo selecionado">N/S</span>'
                : '';
            el.innerHTML = `${warnHtml}${nsHtml}${renderWidgetInner(wg, val, accent)}<div class="resize-handle"></div>`;

            el.querySelectorAll('.stepper-btn').forEach(btn => {
                btn.addEventListener('mousedown', (ev) => ev.stopPropagation());
                btn.addEventListener('click', (ev) => {
                    ev.stopPropagation();
                    const dir = parseInt(btn.dataset.stepDir, 10) || 1;
                    const step = Number(wg.step ?? 1);
                    const cur = Number.isFinite(Number(wg.value)) ? Number(wg.value) : 0;
                    const lo = wg.min ?? -999999;
                    const hi = wg.max ?? 999999;
                    wg.value = Math.min(hi, Math.max(lo, Number((cur + dir * step).toFixed(4))));
                    selectedWidgetId = wg.id;
                    renderCanvas();
                    renderInspector();
                });
            });

            el.addEventListener('mousedown', (e) => {
                if (previewMode || e.target.closest('.stepper-btn')) return;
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
            el.addEventListener('contextmenu', (e) => {
                if (previewMode) return;
                e.preventDefault();
                e.stopPropagation();
                selectedWidgetId = wg.id;
                renderCanvas();
                renderInspector();
                openContextMenu(e.clientX, e.clientY, wg);
            });
            canvas.appendChild(el);
        }
    }

    function closeContextMenu() {
        const menu = document.getElementById('studio-ctx-menu');
        if (menu) menu.classList.remove('open');
    }

    function copyWidgetStyle(wg) {
        clipboardStyle = {
            typography: JSON.parse(JSON.stringify(wg.typography || {})),
            style: JSON.parse(JSON.stringify(wg.style || {})),
            thresholdColors: {
                ok_color: wg.thresholds?.ok_color || '#29d3e8',
                warning_color: wg.thresholds?.warning_color || '#f6b93b',
                critical_color: wg.thresholds?.critical_color || '#f25f5c',
            }
        };
        showToast('Estilo copiado.');
    }

    function pasteWidgetStyle(wg) {
        if (!clipboardStyle) return;
        pushUndo();
        wg.typography = JSON.parse(JSON.stringify(clipboardStyle.typography));
        wg.style = JSON.parse(JSON.stringify(clipboardStyle.style));
        wg.thresholds = {
            ...(wg.thresholds || {}),
            ok_color: clipboardStyle.thresholdColors.ok_color,
            warning_color: clipboardStyle.thresholdColors.warning_color,
            critical_color: clipboardStyle.thresholdColors.critical_color,
        };
        renderCanvas();
        renderInspector();
        showToast('Estilo colado (tamanho e PID preservados).');
    }

    function openContextMenu(clientX, clientY, targetWidget = null) {
        const menu = document.getElementById('studio-ctx-menu');
        if (!menu) return;
        const { w: wDp, h: hDp } = viewportDp(curLayout().viewport);
        const snap = (v) => snapSize > 0 ? Math.round(v / snapSize) * snapSize : Math.round(v);

        const addItem = (label, kbd, onClick, opts = {}) => {
            const btn = document.createElement('button');
            btn.className = 'ctx-item' + (opts.danger ? ' danger' : '') + (opts.disabled ? ' disabled' : '');
            btn.innerHTML = `<span>${label}</span>${kbd ? `<span class="ctx-kbd">${kbd}</span>` : ''}`;
            btn.onclick = (e) => { e.stopPropagation(); closeContextMenu(); onClick(); };
            menu.appendChild(btn);
        };
        const addSep = () => {
            const s = document.createElement('div');
            s.className = 'ctx-sep';
            menu.appendChild(s);
        };
        const addHeader = (text) => {
            const h = document.createElement('div');
            h.className = 'ctx-header';
            h.textContent = text;
            menu.appendChild(h);
        };

        menu.innerHTML = '';
        if (targetWidget) {
            addHeader(targetWidget.label || targetWidget.id);
            addItem('Duplicar', 'Ctrl+D', () => duplicateWidget(targetWidget));
            addItem('Copiar', 'Ctrl+C', () => { clipboardWidget = JSON.parse(JSON.stringify(targetWidget)); showToast('Widget copiado.'); });
            addItem('Copiar estilo', 'Ctrl+Shift+C', () => copyWidgetStyle(targetWidget));
            addItem('Colar estilo', 'Ctrl+Shift+V', () => pasteWidgetStyle(targetWidget), { disabled: !clipboardStyle });
            addSep();
            addItem('Mudar p/ KPI Card', '', () => { pushUndo(); targetWidget.type = 'KPI_CARD'; renderCanvas(); renderInspector(); });
            addItem('Mudar p/ Gauge Radial', '', () => { pushUndo(); targetWidget.type = 'RADIAL_GAUGE'; renderCanvas(); renderInspector(); });
            addItem('Mudar p/ Barra Linear', '', () => { pushUndo(); targetWidget.type = 'LINEAR_BAR'; renderCanvas(); renderInspector(); });
            addItem('Mudar p/ Sparkline', '', () => { pushUndo(); targetWidget.type = 'SPARKLINE_CHART'; renderCanvas(); renderInspector(); });
            addItem('Mudar p/ Botões (+ / −)', '', () => {
                pushUndo();
                targetWidget.type = 'ACTION_STEPPER';
                targetWidget.step ??= 1;
                targetWidget.value ??= 0;
                targetWidget.action_target ??= 'MANUAL';
                renderCanvas(); renderInspector();
            });
            addSep();
            addItem('Trazer para frente', '', () => {
                pushUndo();
                const list = curLayout().widgets;
                const i = list.indexOf(targetWidget);
                if (i >= 0) { list.splice(i, 1); list.push(targetWidget); renderCanvas(); }
            });
            addItem('Enviar para trás', '', () => {
                pushUndo();
                const list = curLayout().widgets;
                const i = list.indexOf(targetWidget);
                if (i >= 0) { list.splice(i, 1); list.unshift(targetWidget); renderCanvas(); }
            });
            addItem('Centralizar horizontal', '', () => { pushUndo(); targetWidget.x_dp = Math.max(0, snap((wDp - targetWidget.w_dp) / 2)); renderCanvas(); renderInspector(); });
            addItem('Centralizar vertical', '', () => { pushUndo(); targetWidget.y_dp = Math.max(0, snap((hDp - targetWidget.h_dp) / 2)); renderCanvas(); renderInspector(); });
            addItem('Alinhar à grade', '', () => {
                pushUndo();
                const g = snapSize || 16;
                targetWidget.x_dp = Math.round(targetWidget.x_dp / g) * g;
                targetWidget.y_dp = Math.round(targetWidget.y_dp / g) * g;
                targetWidget.w_dp = Math.max(80, Math.round(targetWidget.w_dp / g) * g);
                targetWidget.h_dp = Math.max(56, Math.round(targetWidget.h_dp / g) * g);
                renderCanvas(); renderInspector();
            });
            addSep();
            addItem('Remover widget', 'Del', () => deleteWidget(targetWidget.id), { danger: true });
        } else {
            addHeader('Canvas');
            addItem('Colar widget aqui', 'Ctrl+V', () => pasteWidgetAt(ctxClickPos.x, ctxClickPos.y), { disabled: !clipboardWidget });
            addSep();
            addItem('+ KPI Card (RPM)', '', () => addQuickWidget('KPI_CARD', ctxClickPos.x, ctxClickPos.y));
            addItem('+ Gauge Radial (RPM)', '', () => addQuickWidget('RADIAL_GAUGE', ctxClickPos.x, ctxClickPos.y));
            addItem('+ Barra Linear (ECT)', '', () => addQuickWidget('LINEAR_BAR', ctxClickPos.x, ctxClickPos.y, 'PID_0105', 'Temp. Motor', '°C', 20, 120));
            addItem('+ Sparkline (STFT)', '', () => addQuickWidget('SPARKLINE_CHART', ctxClickPos.x, ctxClickPos.y, 'PID_0106', 'STFT Curto', '%', -25, 25));
            addItem('+ Botões de Ação (+ / −)', '', () => addQuickWidget('ACTION_STEPPER', ctxClickPos.x, ctxClickPos.y, 'ACTION_MANUAL', 'Ajuste Manual', 'R$', 0, 1000));
            addItem('+ Nova Fórmula...', '', () => document.getElementById('btn-new-formula').click());
            addSep();
            addItem(snapSize > 0 ? 'Ocultar grade' : 'Mostrar grade 16dp', '', () => document.getElementById('btn-grid').click());
            addItem('Limpar todos os widgets', '', () => {
                if (!curLayout().widgets.length) return;
                if (!confirm('Remover todos os widgets desta página?')) return;
                pushUndo();
                curLayout().widgets = [];
                selectedWidgetId = null;
                renderCanvas(); renderInspector();
            }, { danger: true });
        }

        menu.classList.add('open');
        const mw = menu.offsetWidth || 220;
        const mh = menu.offsetHeight || 260;
        const x = Math.min(window.innerWidth - mw - 8, Math.max(8, clientX));
        const y = Math.min(window.innerHeight - mh - 8, Math.max(8, clientY));
        menu.style.left = `${x}px`;
        menu.style.top = `${y}px`;
    }

    function duplicateWidget(wg) {
        pushUndo();
        const copy = JSON.parse(JSON.stringify(wg));
        copy.id = 'w_' + Date.now();
        copy.x_dp = Math.min(viewportDp(curLayout().viewport).w - copy.w_dp, (copy.x_dp || 0) + 16);
        copy.y_dp = Math.min(viewportDp(curLayout().viewport).h - copy.h_dp, (copy.y_dp || 0) + 16);
        curLayout().widgets.push(copy);
        selectedWidgetId = copy.id;
        renderCanvas();
        renderInspector();
    }

    function pasteWidgetAt(x, y) {
        if (!clipboardWidget) return;
        pushUndo();
        const copy = JSON.parse(JSON.stringify(clipboardWidget));
        const { w: wDp, h: hDp } = viewportDp(curLayout().viewport);
        copy.id = 'w_' + Date.now();
        copy.x_dp = Math.max(0, Math.min(wDp - copy.w_dp, Math.round(x)));
        copy.y_dp = Math.max(0, Math.min(hDp - copy.h_dp, Math.round(y)));
        curLayout().widgets.push(copy);
        selectedWidgetId = copy.id;
        renderCanvas();
        renderInspector();
    }

    function deleteWidget(id) {
        pushUndo();
        curLayout().widgets = curLayout().widgets.filter(w => w.id !== id);
        if (selectedWidgetId === id) selectedWidgetId = null;
        renderCanvas();
        renderInspector();
    }

    function addQuickWidget(type, x, y, src = 'PID_010C', label = 'RPM', unit = 'rpm', min = 0, max = 7000) {
        pushUndo();
        const { w: wDp, h: hDp } = viewportDp(curLayout().viewport);
        const w = type === 'RADIAL_GAUGE' ? 240 : 220;
        const h = type === 'RADIAL_GAUGE' ? 220 : 120;
        const nx = Math.max(0, Math.min(wDp - w, Math.round(x)));
        const ny = Math.max(0, Math.min(hDp - h, Math.round(y)));
        const nw = mkW('w_' + Date.now(), type, nx, ny, w, h, src, label, unit, 0, min, max);
        if (type === 'ACTION_STEPPER') {
            nw.step = 1;
            nw.value = 0;
            nw.action_target = 'MANUAL';
        }
        curLayout().widgets.push(nw);
        selectedWidgetId = nw.id;
        renderCanvas();
        renderInspector();
    }

    function renderInspector() {
        const wrap = document.getElementById('inspector-content');
        const wg = (curLayout().widgets || []).find(w => w.id === selectedWidgetId);
        if (!wg) {
            wrap.innerHTML = '<p style="color:var(--text-3);font-size:12px;">Selecione um widget no canvas ou arraste um PID da esquerda.</p>';
            return;
        }
        const supportedPids = getSupportedPidsForVehicle();
        const allSources = [
            ...supportedPids.map(p => ({ id: p.id, label: `${p.label} (${p.id})` })),
            ...(curLayout().calculated_fields || []).map(c => ({ id: c.id, label: `ƒ ${c.label} (${c.id})` }))
        ];
        if (wg.source_pid && !allSources.some(s => s.id === wg.source_pid)) {
            allSources.unshift({ id: wg.source_pid, label: `⚠ ${wg.source_pid} (não suportado neste veículo)` });
        }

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
                ${wg.type === 'ACTION_STEPPER' ? `
                <div class="field-grid-2">
                    <div class="field-row"><label>Valor Atual</label><input id="i-val" type="number" step="any" class="ctrl-input" value="${wg.value ?? 0}"></div>
                    <div class="field-row"><label>Passo (±)</label><input id="i-step" type="number" step="any" class="ctrl-input" value="${wg.step ?? 1}"></div>
                </div>
                <div class="field-row"><label>Ação / Destino</label>
                    <select id="i-action-target" class="ctrl-select">
                        ${['MANUAL','REVENUE','FUEL_PRICE','GOAL'].map(t => `<option value="${t}" ${(wg.action_target || 'MANUAL') === t ? 'selected' : ''}>${t}</option>`).join('')}
                    </select>
                </div>` : ''}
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
            if (wg.type === 'ACTION_STEPPER') {
                bind('i-val', v => wg.value = parseFloat(v) || 0);
                bind('i-step', v => wg.step = Math.max(0.01, parseFloat(v) || 1));
                bind('i-action-target', v => wg.action_target = v);
            }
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
            let graphicControlsHtml = '';
            if (wg.type === 'RADIAL_GAUGE') {
                graphicControlsHtml = `
                    <div class="field-grid-2">
                        <div class="field-row"><label>Tamanho Arco (%)</label><input id="s-gauge-scale" type="number" class="ctrl-input" value="${st.gauge_scale_pct ?? 82}" min="40" max="100"></div>
                        <div class="field-row"><label>Espessura Arco (dp)</label><input id="s-stroke-w" type="number" class="ctrl-input" value="${st.stroke_width_dp ?? 9}" min="2" max="20"></div>
                    </div>`;
            } else if (wg.type === 'LINEAR_BAR') {
                graphicControlsHtml = `
                    <div class="field-grid-2">
                        <div class="field-row"><label>Altura Barra (dp)</label><input id="s-bar-h" type="number" class="ctrl-input" value="${st.bar_height_dp ?? 12}" min="4" max="48"></div>
                        <div class="field-row"><label>Largura Barra (%)</label><input id="s-bar-w" type="number" class="ctrl-input" value="${st.bar_width_pct ?? 100}" min="30" max="100"></div>
                    </div>`;
            } else if (wg.type === 'SPARKLINE_CHART') {
                graphicControlsHtml = `
                    <div class="field-grid-2">
                        <div class="field-row"><label>Espessura Linha (dp)</label><input id="s-line-w" type="number" step="0.5" class="ctrl-input" value="${st.line_width_dp ?? 2.2}" min="1" max="8"></div>
                        <div class="field-row"><label>Altura Gráfico (%)</label><input id="s-chart-h" type="number" class="ctrl-input" value="${st.chart_height_pct ?? 70}" min="30" max="90"></div>
                    </div>`;
            } else if (wg.type === 'ACTION_STEPPER') {
                graphicControlsHtml = `
                    <div class="field-grid-2">
                        <div class="field-row"><label>Tamanho Botões (dp)</label><input id="s-btn-size" type="number" class="ctrl-input" value="${st.button_size_dp ?? 32}" min="20" max="64"></div>
                        <div class="field-row"><label>Raio Botões (dp)</label><input id="s-btn-rad" type="number" class="ctrl-input" value="${st.button_radius_dp ?? 8}" min="0" max="32"></div>
                    </div>`;
            } else if (wg.type === 'STATUS_BADGE') {
                graphicControlsHtml = `
                    <div class="field-grid-2">
                        <div class="field-row"><label>Padding H Pill (dp)</label><input id="s-badge-px" type="number" class="ctrl-input" value="${st.badge_pad_x_dp ?? 14}" min="4" max="40"></div>
                        <div class="field-row"><label>Padding V Pill (dp)</label><input id="s-badge-py" type="number" class="ctrl-input" value="${st.badge_pad_y_dp ?? 6}" min="2" max="24"></div>
                    </div>`;
            } else {
                graphicControlsHtml = `
                    <div class="field-row"><label>Espaçamento (dp)</label><input id="s-gap" type="number" class="ctrl-input" value="${st.gap_dp ?? 4}" min="0" max="24"></div>`;
            }

            wrap.innerHTML = `
                <div class="style-actions-row">
                    <button id="s-copy-style" class="btn btn-sm" style="justify-content:center;">Copiar estilo</button>
                    <button id="s-paste-style" class="btn btn-sm" style="justify-content:center;" ${clipboardStyle ? '' : 'disabled'}>Colar estilo</button>
                </div>
                <div class="inspector-section-title">Tipografia (Tamanhos)</div>
                <div class="field-row"><label>Família de Fonte</label>
                    <select id="s-font" class="ctrl-select">${FONT_FAMILIES.map(f => `<option value="${f}" ${typo.family === f ? 'selected' : ''}>${f}</option>`).join('')}</select>
                </div>
                <div class="field-grid-2">
                    <div class="field-row"><label>Peso</label>
                        <select id="s-weight" class="ctrl-select">${[400,500,600,700,800,900].map(wt => `<option value="${wt}" ${(typo.weight||700) == wt ? 'selected' : ''}>${wt}</option>`).join('')}</select>
                    </div>
                    <div class="field-row"><label>Alinhamento</label>
                        <select id="s-align" class="ctrl-select">
                            ${['left','center','right'].map(al => `<option value="${al}" ${(typo.align || 'center') === al ? 'selected' : ''}>${al}</option>`).join('')}
                        </select>
                    </div>
                </div>
                <div class="field-grid-2">
                    <div class="field-row"><label>Valor Principal (sp)</label><input id="s-size" type="number" class="ctrl-input" value="${typo.size_sp ?? 24}" min="8" max="96"></div>
                    <div class="field-row"><label>Rótulo / Título (sp)</label><input id="s-label-size" type="number" class="ctrl-input" value="${typo.label_size_sp ?? 11}" min="8" max="48"></div>
                    <div class="field-row"><label>Unidade / Subt. (sp)</label><input id="s-unit-size" type="number" class="ctrl-input" value="${typo.unit_size_sp ?? 11}" min="8" max="40"></div>
                </div>
                <div class="inspector-section-title">Elementos Gráficos</div>
                ${graphicControlsHtml}
                <div class="inspector-section-title">Cartão & Cores</div>
                <div class="field-grid-2">
                    <div class="field-row"><label>Cor Fundo</label><input id="s-bg" type="color" class="color-input" value="${st.bg || '#191f2a'}"></div>
                    <div class="field-row"><label>Cor Texto</label><input id="s-fg" type="color" class="color-input" value="${st.text_color || '#f1f5f9'}"></div>
                    <div class="field-row"><label>Cor Borda</label><input id="s-bd" type="color" class="color-input" value="${st.border || '#252d3d'}"></div>
                    <div class="field-row"><label>Esp. Borda (dp)</label><input id="s-bd-w" type="number" class="ctrl-input" value="${st.border_width_dp ?? 1}" min="0" max="8"></div>
                    <div class="field-row"><label>Raio (dp)</label><input id="s-rad" type="number" class="ctrl-input" value="${st.radius_dp ?? 12}" min="0" max="40"></div>
                    <div class="field-row"><label>Padding (dp)</label><input id="s-pad" type="number" class="ctrl-input" value="${st.padding_dp ?? 8}" min="0" max="32"></div>
                </div>
                <div class="field-row"><label>Opacidade</label><input id="s-op" type="number" step="0.05" class="ctrl-input" value="${st.opacity ?? 1}" min="0.2" max="1"></div>
            `;
            const bind = (id, fn) => {
                const el = document.getElementById(id);
                if (el) el.oninput = (e) => { fn(e.target.value); renderCanvas(); };
            };
            bind('s-font', v => (wg.typography ||= {}).family = v);
            bind('s-weight', v => (wg.typography ||= {}).weight = parseInt(v) || 700);
            bind('s-align', v => (wg.typography ||= {}).align = v);
            bind('s-size', v => (wg.typography ||= {}).size_sp = Math.max(8, Math.min(96, parseInt(v) || 24)));
            bind('s-label-size', v => (wg.typography ||= {}).label_size_sp = Math.max(8, Math.min(48, parseInt(v) || 11)));
            bind('s-unit-size', v => (wg.typography ||= {}).unit_size_sp = Math.max(8, Math.min(40, parseInt(v) || 11)));
            bind('s-gauge-scale', v => (wg.style ||= {}).gauge_scale_pct = Math.max(40, Math.min(100, parseInt(v) || 82)));
            bind('s-stroke-w', v => (wg.style ||= {}).stroke_width_dp = Math.max(2, Math.min(20, parseFloat(v) || 9)));
            bind('s-bar-h', v => (wg.style ||= {}).bar_height_dp = Math.max(4, Math.min(48, parseInt(v) || 12)));
            bind('s-bar-w', v => (wg.style ||= {}).bar_width_pct = Math.max(30, Math.min(100, parseInt(v) || 100)));
            bind('s-line-w', v => (wg.style ||= {}).line_width_dp = Math.max(1, Math.min(8, parseFloat(v) || 2.2)));
            bind('s-chart-h', v => (wg.style ||= {}).chart_height_pct = Math.max(30, Math.min(90, parseInt(v) || 70)));
            bind('s-btn-size', v => (wg.style ||= {}).button_size_dp = Math.max(20, Math.min(64, parseInt(v) || 32)));
            bind('s-btn-rad', v => (wg.style ||= {}).button_radius_dp = Math.max(0, Math.min(32, parseInt(v) || 8)));
            bind('s-badge-px', v => (wg.style ||= {}).badge_pad_x_dp = Math.max(4, Math.min(40, parseInt(v) || 14)));
            bind('s-badge-py', v => (wg.style ||= {}).badge_pad_y_dp = Math.max(2, Math.min(24, parseInt(v) || 6)));
            bind('s-gap', v => (wg.style ||= {}).gap_dp = Math.max(0, Math.min(24, parseInt(v) || 4)));
            bind('s-bg', v => (wg.style ||= {}).bg = v);
            bind('s-fg', v => (wg.style ||= {}).text_color = v);
            bind('s-bd', v => (wg.style ||= {}).border = v);
            bind('s-bd-w', v => (wg.style ||= {}).border_width_dp = Math.max(0, Math.min(8, parseInt(v) || 0)));
            bind('s-rad', v => (wg.style ||= {}).radius_dp = parseInt(v) || 0);
            bind('s-pad', v => (wg.style ||= {}).padding_dp = parseInt(v) || 0);
            bind('s-op', v => (wg.style ||= {}).opacity = parseFloat(v) || 1);
            document.getElementById('s-copy-style').onclick = () => { copyWidgetStyle(wg); renderInspector(); };
            document.getElementById('s-paste-style').onclick = () => pasteWidgetStyle(wg);
        }
    }

    function renderPageTabs() {
        const wrap = document.getElementById('page-tabs');
        wrap.innerHTML = '';
        pages.forEach((p, idx) => {
            const b = document.createElement('button');
            b.className = 'page-tab' + (idx === currentPageIdx ? ' active' : '');
            b.textContent = p.name;
            b.onclick = () => {
                currentPageIdx = idx;
                selectedWidgetId = null;
                if (curLayout().vehicle_preset && (catalog.vehicle_presets || []).some(v => v.id === curLayout().vehicle_preset)) {
                    selectedVehiclePreset = curLayout().vehicle_preset;
                }
                syncViewportControls();
                renderAll();
            };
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
        renderVehiclePresetSelector();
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

    function stopSimTimers() {
        clearInterval(previewTimer);
        previewTimer = null;
        clearTimeout(tripLoopTimer);
        tripLoopTimer = null;
    }

    function updateSimBarVisibility() {
        const bar = document.getElementById('sim-bar');
        const tripCtrls = document.getElementById('sim-trip-controls');
        const tlRow = document.getElementById('sim-timeline-row');
        if (bar) bar.classList.toggle('open', previewMode);
        const isTrip = simSource === 'trip';
        if (tripCtrls) tripCtrls.style.display = isTrip ? 'flex' : 'none';
        if (tlRow) tlRow.style.display = isTrip ? 'flex' : 'none';
        const srcSel = document.getElementById('sim-source');
        if (srcSel) srcSel.value = simSource;
        const btn = document.getElementById('btn-mode');
        if (btn) {
            btn.textContent = previewMode ? '■ Parar Preview' : '▶ Preview ao Vivo';
            btn.classList.toggle('active', previewMode);
        }
    }

    function buildTripFrames(rawPoints) {
        const frames = [];
        const last = {};
        let prevTs = null;
        let tripDistKm = 0;
        let tripFuelL = 0;
        let engineTimeS = 0;

        const pickNum = (val) => {
            if (val === null || val === undefined || val === '') return undefined;
            const n = Number(val);
            return Number.isFinite(n) ? n : undefined;
        };

        for (const pt of rawPoints) {
            const tsMs = Date.parse(pt.timestamp) || (prevTs ? prevTs + 1000 : Date.now());
            const dtSec = prevTs !== null ? Math.min(30, Math.max(0, (tsMs - prevTs) / 1000)) : 0;
            prevTs = tsMs;

            const raw = {};
            if (pt.raw_pids && typeof pt.raw_pids === 'object') {
                for (const [k, v] of Object.entries(pt.raw_pids)) raw[k.toLowerCase()] = v;
            }

            const setIf = (pid, v) => {
                const n = pickNum(v);
                if (n !== undefined) last[pid] = n;
            };

            setIf('PID_010C', pt.rpm);
            setIf('PID_010D', pt.speed);
            setIf('PID_0105', pt.coolant_temp);
            setIf('PID_010F', pt.intake_temp);
            setIf('PID_0146', pt.ambient_temp);
            setIf('PID_0142', pt.voltage);
            setIf('PID_012F', pt.fuel_level);
            setIf('PID_FUEL_LPH', pt.fuel_rate);
            setIf('PID_0104', pt.engine_load);
            setIf('PID_0111', pt.throttle_pos);

            setIf('PID_010B', raw.k0b ?? raw.kb ?? raw.map ?? raw.pid_010b);
            setIf('PID_0106', raw.k06 ?? raw.k6 ?? raw.stft ?? raw.pid_0106);
            setIf('PID_0107', raw.k07 ?? raw.k7 ?? raw.ltft ?? raw.pid_0107);
            setIf('PID_010E', raw.k0e ?? raw.ke ?? raw.timing ?? raw.pid_010e);
            setIf('PID_0110', raw.k10 ?? raw.maf ?? raw.pid_0110);
            setIf('PID_0114', raw.k14 ?? raw.o2_b1s1 ?? raw.pid_0114);
            setIf('PID_0115', raw.k15 ?? raw.o2_b1s2 ?? raw.pid_0115);
            setIf('PID_0152', raw.k22eth ?? raw.k52 ?? raw.ethanol ?? raw.pid_0152);
            setIf('PID_INJ_PULSE_MS', raw.inj_ms ?? raw.k21a0_inj ?? raw.pid_inj_pulse_ms);
            setIf('PID_BOOST_KPA', raw.boost ?? raw.kff1202 ?? raw.pid_boost_kpa);

            const spd = last.PID_010D ?? 0;
            const rpm = last.PID_010C ?? 0;
            const fr = last.PID_FUEL_LPH ?? 0;

            if (dtSec > 0) {
                tripDistKm += spd * (dtSec / 3600);
                tripFuelL += fr * (dtSec / 3600);
                if (rpm >= 300) engineTimeS += dtSec;
            }

            const values = { ...last };
            if (last.PID_010D !== undefined && last.PID_FUEL_LPH !== undefined) {
                values.PID_INSTANT_KML = (spd > 1 && fr > 0.05) ? Math.min(35, spd / fr) : 0;
            }
            if (tripDistKm > 0 || last.PID_010D !== undefined) values.PID_TRIP_DIST = tripDistKm;
            if (engineTimeS > 0 || last.PID_010C !== undefined) values.PID_ENGINE_TIME = engineTimeS;
            if (tripFuelL > 0.001) values.PID_AVG_KML = Math.min(35, tripDistKm / tripFuelL);

            const d = new Date(tsMs);
            const tsLabel = d.toLocaleString('pt-BR', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit' });
            frames.push({ tsMs, tsLabel, values });
        }
        return frames;
    }

    function applyTripFrame(idx) {
        if (!tripFrames.length) return;
        const safeIdx = Math.max(0, Math.min(tripFrames.length - 1, idx));
        tripCursor = safeIdx;
        const frame = tripFrames[safeIdx];
        simValues = { ...frame.values };
        for (const w of curLayout().widgets || []) {
            if (w.type === 'SPARKLINE_CHART') {
                const v = getCurrentValue(w.source_pid);
                if (Number.isFinite(v)) {
                    const arr = (sparkHistory[w.id] ||= []);
                    arr.push(v);
                    if (arr.length > 24) arr.shift();
                }
            }
        }
        const scrub = document.getElementById('sim-scrubber');
        if (scrub) scrub.value = safeIdx;
        const lbl = document.getElementById('sim-time-label');
        if (lbl) {
            const rpmTxt = Number.isFinite(frame.values.PID_010C) ? Math.round(frame.values.PID_010C) : 'N/A';
            const spdTxt = Number.isFinite(frame.values.PID_010D) ? Math.round(frame.values.PID_010D) : 'N/A';
            lbl.textContent = `${frame.tsLabel} • ${safeIdx + 1}/${tripFrames.length} • ${rpmTxt} rpm • ${spdTxt} km/h`;
        }
        renderCanvas();
    }

    function scheduleNextTripTick() {
        clearTimeout(tripLoopTimer);
        if (!previewMode || simSource !== 'trip' || simPaused || !tripFrames.length) return;
        const nextIdx = (tripCursor + 1) % tripFrames.length;
        const rawDt = nextIdx > tripCursor
            ? (tripFrames[nextIdx].tsMs - tripFrames[tripCursor].tsMs)
            : 500;
        const delayMs = Math.min(1200, Math.max(60, Math.round(rawDt / Math.max(1, simSpeed))));
        tripLoopTimer = setTimeout(() => {
            if (!previewMode || simSource !== 'trip' || simPaused) return;
            applyTripFrame(nextIdx);
            scheduleNextTripTick();
        }, delayMs);
    }

    async function loadTripSamples(deviceId, sessionId) {
        stopSimTimers();
        const lbl = document.getElementById('sim-time-label');
        if (lbl) lbl.textContent = 'Carregando amostras da viagem...';
        try {
            const url = `${API_URL}/api/veiculos/${encodeURIComponent(deviceId)}/viagens/${encodeURIComponent(sessionId)}/amostras?limit=2000`;
            let res = await fetch(url, { cache: 'no-store' });
            if (!res.ok) {
                const fbUrl = `${API_URL}/api/veiculos/${encodeURIComponent(deviceId)}/rota?session_id=${encodeURIComponent(sessionId)}&limit=2000`;
                res = await fetch(fbUrl, { cache: 'no-store' });
            }
            if (!res.ok) throw new Error(`HTTP ${res.status}`);
            const pts = await res.json();
            tripFrames = buildTripFrames(Array.isArray(pts) ? pts : []);
            sparkHistory = {};
            const scrub = document.getElementById('sim-scrubber');
            if (scrub) {
                scrub.min = 0;
                scrub.max = Math.max(0, tripFrames.length - 1);
                scrub.value = 0;
            }
            if (!tripFrames.length) {
                if (lbl) lbl.textContent = 'Viagem sem amostras.';
                simValues = {};
                renderCanvas();
                return;
            }
            applyTripFrame(0);
            if (!simPaused) scheduleNextTripTick();
        } catch (err) {
            console.error('loadTripSamples:', err);
            tripFrames = [];
            if (lbl) lbl.textContent = `Erro ao carregar amostras da trip (${err.message || 'rede'}).`;
            showToast('Falha ao carregar amostras da viagem.', true);
        }
    }

    async function loadSimTrips(deviceId) {
        const tripSel = document.getElementById('sim-trip-select');
        const lbl = document.getElementById('sim-time-label');
        if (!tripSel) return;
        tripSel.innerHTML = '<option value="">Carregando...</option>';
        try {
            const res = await fetch(`${API_URL}/api/veiculos/${encodeURIComponent(deviceId)}/viagens`);
            if (!res.ok) throw new Error(`HTTP ${res.status}`);
            const rows = await res.json();
            simTrips = (Array.isArray(rows) ? rows : []).filter(t => t.session_id && (t.total_amostras || 0) > 0);
            if (!simTrips.length) {
                tripSel.innerHTML = '<option value="">Sem viagens</option>';
                tripFrames = [];
                if (lbl) lbl.textContent = 'Nenhuma viagem gravada para este dispositivo.';
                return;
            }
            tripSel.innerHTML = simTrips.map(t => {
                const dt = t.inicio_viagem
                    ? new Date(t.inicio_viagem).toLocaleString('pt-BR', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' })
                    : t.session_id;
                const dur = t.duracao_minutos != null ? `${Number(t.duracao_minutos).toFixed(1)}min` : '?';
                const maxV = t.vel_max_kmh != null ? `max ${Math.round(t.vel_max_kmh)} km/h` : 's/ vel';
                return `<option value="${t.session_id}">${dt} • ${dur} • ${t.total_amostras} pts • ${maxV}</option>`;
            }).join('');
            await loadTripSamples(deviceId, simTrips[0].session_id);
        } catch {
            tripSel.innerHTML = '<option value="">Erro ao listar</option>';
            if (lbl) lbl.textContent = 'Erro ao carregar viagens.';
        }
    }

    async function loadSimVehicles() {
        const devSel = document.getElementById('sim-device-select');
        if (!devSel) return;
        devSel.innerHTML = '<option value="">Carregando...</option>';
        try {
            const res = await fetch(`${API_URL}/api/veiculos`);
            if (!res.ok) throw new Error(`HTTP ${res.status}`);
            const rows = await res.json();
            simVehicles = Array.isArray(rows) ? rows : [];
            if (!simVehicles.length) {
                devSel.innerHTML = '<option value="">Sem dispositivos</option>';
                return;
            }
            devSel.innerHTML = simVehicles.map(v => {
                const name = v.veiculo_apelido || v.modelo || v.device_id;
                return `<option value="${v.device_id}">${name} (${v.device_id})</option>`;
            }).join('');
            const preferred = getSession()?.device_id;
            const pick = simVehicles.find(v => v.device_id === preferred)?.device_id
                || simVehicles.find(v => v.device_id === 'ferrum-headunit')?.device_id
                || simVehicles[0].device_id;
            devSel.value = pick;
            await loadSimTrips(pick);
        } catch {
            devSel.innerHTML = '<option value="">Erro ao listar</option>';
            showToast('Falha ao listar veículos para simulação.', true);
        }
    }

    function startSyntheticLoop() {
        stopSimTimers();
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
                PID_0114: 0.45 + Math.sin(simPhase * 2.1) * 0.35,
                PID_0115: 0.66 + Math.cos(simPhase * 0.4) * 0.04,
                PID_012F: 62,
                PID_0146: 27 + Math.sin(simPhase * 0.08) * 3,
                PID_0152: 27,
                PID_BOOST_KPA: 20 + Math.sin(simPhase * 1.1) * 55,
                PID_INJ_PULSE_MS: 3.4 + Math.sin(simPhase) * 1.8,
                PID_FUEL_LPH: 4.5 + Math.sin(simPhase) * 2.5,
                PID_INSTANT_KML: 14 + Math.cos(simPhase * 0.7) * 6,
                PID_AVG_KML: 12.6,
                PID_ACCEL_0_100: 11.8,
                PID_EV_SOH: 96.4,
                PID_EV_SOC: 78.5,
                PID_EV_MIN_CELL_MV: 3910 + Math.sin(simPhase * 0.3) * 8,
                PID_EV_MAX_CELL_MV: 3924 + Math.sin(simPhase * 0.3) * 8,
                PID_EV_CELL_DELTA_MV: 12 + Math.abs(Math.sin(simPhase * 0.5) * 6),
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
    }

    function togglePreview(forceSource = null) {
        if (forceSource && previewMode && simSource === forceSource) {
            previewMode = false;
        } else if (forceSource) {
            simSource = forceSource;
            previewMode = true;
        } else {
            previewMode = !previewMode;
        }
        updateSimBarVisibility();
        stopSimTimers();
        if (previewMode) {
            simPaused = false;
            const pp = document.getElementById('sim-play-pause');
            if (pp) pp.textContent = '⏸';
            if (simSource === 'trip') {
                if (!simVehicles.length) loadSimVehicles();
                else if (tripFrames.length) {
                    applyTripFrame(tripCursor);
                    scheduleNextTripTick();
                }
            } else {
                startSyntheticLoop();
            }
        } else {
            simValues = {};
            renderCanvas();
        }
    }

    async function boot() {
        try {
            const res = await fetch(`${API_URL}/api/dashboards/catalog`);
            if (res.ok) catalog = mergeCatalog(await res.json());
        } catch {
            catalog = mergeCatalog(null);
        }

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
                id: 'w_' + Date.now(), type: p.widgetType || 'KPI_CARD', x_dp: x, y_dp: y, w_dp: 200, h_dp: 120,
                source_pid: p.id, label: p.label, unit: p.unit || '', decimals: p.decimals ?? 1, min: p.min ?? 0, max: p.max ?? 100,
                thresholds: { ok_color: '#29d3e8', warning_color: '#f6b93b', critical_color: '#f25f5c' },
                typography: { family: 'JetBrains Mono', weight: 700, size_sp: 26, align: 'center', tabular: true },
                style: { bg: '#191f2a', border: '#252d3d', radius_dp: 12, opacity: 1, padding_dp: 10, text_color: '#f1f5f9' }
            };
            if (nw.type === 'ACTION_STEPPER') {
                nw.step = p.step ?? 1;
                nw.value = p.value ?? 0;
                nw.action_target = 'MANUAL';
            }
            curLayout().widgets.push(nw);
            selectedWidgetId = nw.id;
            renderCanvas();
            renderInspector();
        };
        canvas.onclick = () => { selectedWidgetId = null; closeContextMenu(); renderCanvas(); renderInspector(); };
        canvas.addEventListener('contextmenu', (e) => {
            if (previewMode) return;
            e.preventDefault();
            const rect = canvas.getBoundingClientRect();
            ctxClickPos = {
                x: Math.max(0, ((e.clientX - rect.left) / zoom)),
                y: Math.max(0, ((e.clientY - rect.top) / zoom))
            };
            openContextMenu(e.clientX, e.clientY, null);
        });
        document.addEventListener('click', (e) => {
            if (!e.target.closest('#studio-ctx-menu')) closeContextMenu();
        });
        document.addEventListener('scroll', closeContextMenu, true);

        document.getElementById('btn-load-template').onclick = () => {
            const key = document.getElementById('template-select').value;
            if (!key) { showToast('Selecione um preset primeiro.', true); return; }
            pushUndo();
            const p = buildPresetPage(key);
            pages.push(p);
            currentPageIdx = pages.length - 1;
            selectedWidgetId = null;
            syncViewportControls();
            renderAll();
            showToast(`Preset "${p.name}" carregado em nova aba!`);
        };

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
        document.getElementById('btn-mode').onclick = () => togglePreview();
        document.getElementById('btn-sim-trip').onclick = () => togglePreview('trip');
        document.getElementById('sim-close').onclick = () => { if (previewMode) togglePreview(); };
        document.getElementById('sim-source').onchange = (e) => {
            simSource = e.target.value;
            updateSimBarVisibility();
            stopSimTimers();
            if (simSource === 'trip') {
                if (!simVehicles.length) loadSimVehicles();
                else if (tripFrames.length) {
                    applyTripFrame(tripCursor);
                    if (!simPaused) scheduleNextTripTick();
                }
            } else {
                startSyntheticLoop();
            }
        };
        document.getElementById('sim-device-select').onchange = (e) => {
            if (e.target.value) loadSimTrips(e.target.value);
        };
        document.getElementById('sim-trip-select').onchange = (e) => {
            const dev = document.getElementById('sim-device-select').value;
            if (dev && e.target.value) loadTripSamples(dev, e.target.value);
        };
        document.getElementById('sim-play-pause').onclick = (e) => {
            simPaused = !simPaused;
            e.target.textContent = simPaused ? '▶' : '⏸';
            if (simPaused) clearTimeout(tripLoopTimer);
            else scheduleNextTripTick();
        };
        document.getElementById('sim-speed').onchange = (e) => {
            simSpeed = parseFloat(e.target.value) || 5;
            if (!simPaused) scheduleNextTripTick();
        };
        document.getElementById('sim-scrubber').oninput = (e) => {
            const idx = parseInt(e.target.value, 10) || 0;
            applyTripFrame(idx);
            if (!simPaused) scheduleNextTripTick();
        };
        document.getElementById('btn-save').onclick = saveAndSync;
        document.getElementById('pid-search').oninput = renderCatalog;
        document.getElementById('vehicle-preset-select').onchange = (e) => {
            selectedVehiclePreset = e.target.value;
            localStorage.setItem('ferrum_studio_vehicle_preset', selectedVehiclePreset);
            curLayout().vehicle_preset = selectedVehiclePreset;
            renderVehiclePresetSelector();
            renderCatalog();
            renderCanvas();
            renderInspector();
            const preset = getActiveVehiclePreset();
            showToast(`Veículo: ${preset.label} (${getSupportedPidsForVehicle().length} PIDs)`);
        };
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
            const tag = (e.target && e.target.tagName || '').toUpperCase();
            const typing = tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT';
            if (e.key === 'Escape') { closeContextMenu(); return; }
            if (typing) return;
            if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'z') { e.preventDefault(); document.getElementById('btn-undo').click(); }
            if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'y') { e.preventDefault(); document.getElementById('btn-redo').click(); }
            const sel = (curLayout().widgets || []).find(w => w.id === selectedWidgetId);
            if ((e.ctrlKey || e.metaKey) && e.shiftKey && e.key.toLowerCase() === 'c' && sel) {
                e.preventDefault();
                copyWidgetStyle(sel);
                return;
            }
            if ((e.ctrlKey || e.metaKey) && e.shiftKey && e.key.toLowerCase() === 'v' && sel && clipboardStyle) {
                e.preventDefault();
                pasteWidgetStyle(sel);
                return;
            }
            if ((e.ctrlKey || e.metaKey) && !e.shiftKey && e.key.toLowerCase() === 'c' && sel) {
                e.preventDefault();
                clipboardWidget = JSON.parse(JSON.stringify(sel));
                showToast('Widget copiado.');
            }
            if ((e.ctrlKey || e.metaKey) && !e.shiftKey && e.key.toLowerCase() === 'v' && clipboardWidget) {
                e.preventDefault();
                pasteWidgetAt(ctxClickPos.x, ctxClickPos.y);
            }
            if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'd' && sel) {
                e.preventDefault();
                duplicateWidget(sel);
            }
            if ((e.key === 'Delete' || e.key === 'Backspace') && sel) {
                e.preventDefault();
                deleteWidget(sel.id);
            }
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
            const chips = getSupportedPidsForVehicle().slice(0, 12);
            document.getElementById('f-pid-chips').innerHTML = chips.map(p => `<span class="chip" data-id="${p.id}">${p.id}</span>`).join('');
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

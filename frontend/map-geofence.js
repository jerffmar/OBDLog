/* AutoMetrics / FerrumOBD — Map Context Menu, Places, Geofence Areas & Optional Push Alerts */
(() => {
    const STORAGE_KEY = 'autometrics_map_geofences_v1';
    const PUSH_KEY = 'autometrics_map_push_enabled';
    const ICONS = ['📍', '🏠', '🏢', '⛽', '🔧', '🅿️', '⭐', '🛒', '🏥', '⚠️'];
    const QUICK_COLORS = ['#22d3ee', '#34d399', '#6366f1', '#f59e0b', '#f87171', '#a78bfa', '#ec4899'];

    let map = null;
    let apiUrl = '';
    let session = null;
    let layerGroup = null;
    let drawLayerGroup = null;
    let items = []; // [{ id, remoteId, kind: 'place'|'area', name, data_json }]
    let pushEnabled = localStorage.getItem(PUSH_KEY) === '1';

    // Context menu state
    let ctxLatLng = null;
    let ctxPlace = null;
    let ctxArea = null;

    // Drawing / editing polygon state
    let drawMode = null; // null | 'new-area' | 'edit-area'
    let drawPoints = [];
    let drawEditingAreaId = null;
    let drawPolyline = null;
    let drawRubber = null;
    let drawOriginMarker = null;
    let drawVertexMarkers = [];

    // Geofence entry state (edge-triggered)
    let insideState = {};
    let lastAlertAt = {};
    let initializedPresence = false;

    function uid() {
        return 'gf_' + Date.now() + '_' + Math.random().toString(36).slice(2, 7);
    }

    function authHeaders() {
        const h = { 'Content-Type': 'application/json' };
        if (session?.token) h['Authorization'] = `Bearer ${session.token}`;
        if (session?.email) h['X-Client-Email'] = session.email;
        if (session?.device_id) h['X-Device-Id'] = session.device_id;
        return h;
    }

    function toast(msg, isAlert = false) {
        const el = document.getElementById('map-toast');
        if (!el) return;
        el.textContent = msg;
        el.style.borderColor = isAlert ? '#f87171' : '#22d3ee';
        el.style.display = 'block';
        clearTimeout(el._t);
        el._t = setTimeout(() => el.style.display = 'none', isAlert ? 5000 : 2800);
    }

    function playAlertChime() {
        try {
            const Ctx = window.AudioContext || window.webkitAudioContext;
            if (!Ctx) return;
            const ctx = new Ctx();
            const osc = ctx.createOscillator();
            const gain = ctx.createGain();
            osc.type = 'sine';
            osc.frequency.value = 880;
            gain.gain.value = 0.08;
            osc.connect(gain);
            gain.connect(ctx.destination);
            osc.start();
            setTimeout(() => { osc.stop(); ctx.close(); }, 220);
        } catch {}
    }

    function haversineMeters(lat1, lon1, lat2, lon2) {
        const R = 6371000;
        const dLat = (lat2 - lat1) * Math.PI / 180;
        const dLon = (lon2 - lon1) * Math.PI / 180;
        const a = Math.sin(dLat / 2) ** 2 +
            Math.cos(lat1 * Math.PI / 180) * Math.cos(lat2 * Math.PI / 180) * Math.sin(dLon / 2) ** 2;
        return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    function pointInPolygon(pt, polygon) {
        if (!Array.isArray(polygon) || polygon.length < 3) return false;
        const x = pt[0], y = pt[1];
        let inside = false;
        for (let i = 0, j = polygon.length - 1; i < polygon.length; j = i++) {
            const xi = polygon[i][0], yi = polygon[i][1];
            const xj = polygon[j][0], yj = polygon[j][1];
            const intersect = ((yi > y) !== (yj > y)) && (x < (xj - xi) * (y - yi) / ((yj - yi) || 1e-12) + xi);
            if (intersect) inside = !inside;
        }
        return inside;
    }

    function saveLocal() {
        try { localStorage.setItem(STORAGE_KEY, JSON.stringify(items)); } catch {}
    }

    function loadLocal() {
        try {
            const parsed = JSON.parse(localStorage.getItem(STORAGE_KEY) || '[]');
            if (Array.isArray(parsed)) items = parsed;
        } catch { items = []; }
    }

    async function syncFromServer() {
        if (!apiUrl || !session?.email) return;
        try {
            const res = await fetch(`${apiUrl}/api/geofences`, { headers: authHeaders(), cache: 'no-store' });
            if (!res.ok) return;
            const data = await res.json();
            if (Array.isArray(data.items)) {
                items = data.items.map(r => ({
                    id: r.id,
                    remoteId: r.id,
                    kind: r.kind,
                    name: r.name,
                    data_json: r.data_json || {},
                }));
                saveLocal();
                renderAll();
            }
        } catch {}
    }

    async function persistUpsert(item) {
        saveLocal();
        renderAll();
        if (!apiUrl || !session?.email) return;
        const body = {
            kind: item.kind,
            name: item.name,
            data_json: item.data_json,
            email: session.email,
            device_id: session.device_id,
        };
        try {
            if (item.remoteId) {
                const res = await fetch(`${apiUrl}/api/geofences/${encodeURIComponent(item.remoteId)}`, {
                    method: 'PUT', headers: authHeaders(), body: JSON.stringify(body),
                });
                if (res.ok) return;
            } else {
                const res = await fetch(`${apiUrl}/api/geofences`, {
                    method: 'POST', headers: authHeaders(), body: JSON.stringify(body),
                });
                if (res.ok) {
                    const created = await res.json();
                    item.remoteId = created.id;
                    item.id = created.id;
                    saveLocal();
                    renderAll();
                }
            }
        } catch {}
    }

    async function persistDelete(item) {
        items = items.filter(x => x.id !== item.id);
        delete insideState[item.id];
        saveLocal();
        renderAll();
        if (!apiUrl || !session?.email || !item.remoteId) return;
        try {
            await fetch(`${apiUrl}/api/geofences/${encodeURIComponent(item.remoteId)}?email=${encodeURIComponent(session.email)}&device_id=${encodeURIComponent(session.device_id || '')}`, {
                method: 'DELETE', headers: authHeaders(),
            });
        } catch {}
    }

    function updatePushButton() {
        const btn = document.getElementById('btn-toggle-geofence-push');
        if (!btn) return;
        btn.textContent = pushEnabled ? '🔔 Push Áreas: ON' : '🔕 Push Áreas: OFF';
        btn.style.color = pushEnabled ? '#34d399' : '';
        btn.style.borderColor = pushEnabled ? 'rgba(52,211,153,0.45)' : '';
    }

    async function togglePushAlerts() {
        if (!pushEnabled) {
            if ('Notification' in window && Notification.permission === 'default') {
                const perm = await Notification.requestPermission();
                if (perm !== 'granted') {
                    toast('Permissão de notificação negada — alertas serão exibidos apenas na tela.', true);
                }
            }
            pushEnabled = true;
            toast('Notificações push de áreas ativadas.');
        } else {
            pushEnabled = false;
            toast('Notificações push de áreas desativadas.');
        }
        localStorage.setItem(PUSH_KEY, pushEnabled ? '1' : '0');
        updatePushButton();
    }

    function sendEnterNotification(item, vehicleName, speed, engineOn) {
        const now = Date.now();
        if (now - (lastAlertAt[item.id] || 0) < 60000) return;
        lastAlertAt[item.id] = now;
        const kindLabel = item.kind === 'area' ? 'área' : 'local';
        const title = `Veículo entrou em: ${item.name}`;
        const spdTxt = speed != null ? `${Math.round(speed)} km/h` : '-- km/h';
        const engTxt = engineOn ? 'Motor Ligado' : 'Motor Desligado';
        const body = `${vehicleName} entrou na ${kindLabel} "${item.name}". ${engTxt} • ${spdTxt}.`;

        toast(`🔔 ${body}`, true);
        playAlertChime();
        if ('Notification' in window && Notification.permission === 'granted') {
            try { new Notification(title, { body }); } catch {}
        }
    }

    function checkVehiclePosition(lat, lon, vehicleName, speed, engineOn) {
        if (!Number.isFinite(lat) || !Number.isFinite(lon)) return;
        for (const item of items) {
            const d = item.data_json || {};
            let isInside = false;
            if (item.kind === 'area' && Array.isArray(d.points) && d.points.length >= 3) {
                isInside = pointInPolygon([lat, lon], d.points);
            } else if (item.kind === 'place' && Number.isFinite(d.lat) && Number.isFinite(d.lon) && (Number(d.radius_m) || 0) > 0) {
                isInside = haversineMeters(lat, lon, Number(d.lat), Number(d.lon)) <= Number(d.radius_m);
            }
            const wasInside = !!insideState[item.id];
            insideState[item.id] = isInside;
            if (initializedPresence && pushEnabled && d.notify_on_enter && !wasInside && isInside) {
                sendEnterNotification(item, vehicleName || 'Veículo', speed, engineOn);
            }
        }
        initializedPresence = true;
    }

    function renderAll() {
        if (!map || !layerGroup) return;
        layerGroup.clearLayers();
        for (const item of items) {
            const d = item.data_json || {};
            if (item.kind === 'place') {
                if (!Number.isFinite(Number(d.lat)) || !Number.isFinite(Number(d.lon))) continue;
                const lat = Number(d.lat), lon = Number(d.lon);
                const color = d.color || '#22d3ee';
                const icon = d.icon || '📍';
                const radius = Math.max(0, Number(d.radius_m) || 0);
                if (radius > 0) {
                    const circle = L.circle([lat, lon], {
                        radius,
                        color,
                        fillColor: color,
                        fillOpacity: 0.14,
                        weight: 1.5,
                        dashArray: '4 4',
                    });
                    circle.on('contextmenu', (ev) => {
                        L.DomEvent.stopPropagation(ev);
                        openCtxMenu(ev.originalEvent.clientX, ev.originalEvent.clientY, ev.latlng, item, null);
                    });
                    layerGroup.addLayer(circle);
                }
                const marker = L.marker([lat, lon], {
                    icon: L.divIcon({
                        className: '',
                        html: `<div class="map-place-pin" style="background:${color};">${icon}</div>`,
                        iconSize: [32, 32],
                        iconAnchor: [16, 16],
                    }),
                });
                const notifyTag = d.notify_on_enter ? ' • 🔔 Push ON' : '';
                marker.bindPopup(
                    `<strong>${icon} ${escapeHtml(item.name)}</strong><br>` +
                    (d.description ? `<span>${escapeHtml(d.description)}</span><br>` : '') +
                    `<small>Raio: ${radius} m${notifyTag}</small><br>` +
                    `<small>${lat.toFixed(6)}, ${lon.toFixed(6)}</small><br>` +
                    `<div style="display:flex;gap:6px;margin-top:6px;">` +
                    `<button class="btn-micro" onclick="window.MapGeofence.editPlace('${item.id}')">Editar</button>` +
                    `<button class="btn-micro" style="color:#f87171;" onclick="window.MapGeofence.deleteItem('${item.id}')">Excluir</button>` +
                    `</div>`
                );
                marker.on('contextmenu', (ev) => {
                    L.DomEvent.stopPropagation(ev);
                    openCtxMenu(ev.originalEvent.clientX, ev.originalEvent.clientY, ev.latlng, item, null);
                });
                layerGroup.addLayer(marker);
            } else if (item.kind === 'area' && Array.isArray(d.points) && d.points.length >= 3) {
                if (drawMode === 'edit-area' && drawEditingAreaId === item.id) continue;
                const color = d.color || '#6366f1';
                const opacity = Number.isFinite(Number(d.opacity)) ? Number(d.opacity) : 0.22;
                const poly = L.polygon(d.points, {
                    color,
                    fillColor: color,
                    fillOpacity: opacity,
                    weight: 2.5,
                });
                const notifyTag = d.notify_on_enter ? ' • 🔔 Push ON' : '';
                poly.bindPopup(
                    `<strong>⬡ ${escapeHtml(item.name)}</strong><br>` +
                    (d.description ? `<span>${escapeHtml(d.description)}</span><br>` : '') +
                    `<small>${d.points.length} vértices${notifyTag}</small><br>` +
                    `<div style="display:flex;gap:6px;margin-top:6px;">` +
                    `<button class="btn-micro" onclick="window.MapGeofence.editArea('${item.id}')">Editar</button>` +
                    `<button class="btn-micro" style="color:#f87171;" onclick="window.MapGeofence.deleteItem('${item.id}')">Excluir</button>` +
                    `</div>`
                );
                poly.on('contextmenu', (ev) => {
                    L.DomEvent.stopPropagation(ev);
                    openCtxMenu(ev.originalEvent.clientX, ev.originalEvent.clientY, ev.latlng, null, item);
                });
                layerGroup.addLayer(poly);
            }
        }
    }

    function escapeHtml(s) {
        return String(s || '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
    }

    function closeCtxMenu() {
        const m = document.getElementById('map-ctx-menu');
        if (m) m.classList.remove('open');
    }

    function findAreaContaining(latlng) {
        for (const item of items) {
            if (item.kind === 'area' && Array.isArray(item.data_json?.points)) {
                if (pointInPolygon([latlng.lat, latlng.lng], item.data_json.points)) return item;
            }
        }
        return null;
    }

    function openCtxMenu(clientX, clientY, latlng, placeItem = null, areaItem = null) {
        const menu = document.getElementById('map-ctx-menu');
        if (!menu || !latlng) return;
        ctxLatLng = latlng;
        ctxPlace = placeItem;
        ctxArea = areaItem || findAreaContaining(latlng);

        const addHeader = (t) => {
            const h = document.createElement('div');
            h.className = 'map-ctx-header';
            h.textContent = t;
            menu.appendChild(h);
        };
        const addSep = () => {
            const s = document.createElement('div');
            s.className = 'map-ctx-sep';
            menu.appendChild(s);
        };
        const addItem = (label, onClick, opts = {}) => {
            const b = document.createElement('button');
            b.type = 'button';
            b.className = 'map-ctx-item' + (opts.danger ? ' danger' : '') + (opts.disabled ? ' disabled' : '');
            b.textContent = label;
            b.onclick = (e) => { e.stopPropagation(); closeCtxMenu(); if (!opts.disabled) onClick(); };
            menu.appendChild(b);
        };

        menu.innerHTML = '';
        addHeader(`${latlng.lat.toFixed(5)}, ${latlng.lng.toFixed(5)}`);
        addItem('Copiar latitude e longitude', () => {
            const txt = `${latlng.lat.toFixed(6)}, ${latlng.lng.toFixed(6)}`;
            if (navigator.clipboard?.writeText) navigator.clipboard.writeText(txt).catch(() => {});
            toast(`Copiado: ${txt}`);
        });
        addSep();
        addItem('Adicionar local', () => openPlaceModal(null, latlng));
        addItem('Mapear área', () => startAreaDrawing(latlng));
        addSep();
        addItem(ctxPlace ? `Editar local (${ctxPlace.name})` : 'Editar local', () => openPlaceModal(ctxPlace, latlng), { disabled: !ctxPlace });
        addItem('Excluir local', () => { if (ctxPlace && confirm(`Excluir local "${ctxPlace.name}"?`)) persistDelete(ctxPlace); }, { danger: true, disabled: !ctxPlace });
        addSep();
        addItem(ctxArea ? `Editar área (${ctxArea.name})` : 'Editar área', () => openAreaModal(ctxArea), { disabled: !ctxArea });
        addItem('Excluir área', () => { if (ctxArea && confirm(`Excluir área "${ctxArea.name}"?`)) persistDelete(ctxArea); }, { danger: true, disabled: !ctxArea });

        menu.classList.add('open');
        const mw = menu.offsetWidth || 230;
        const mh = menu.offsetHeight || 280;
        menu.style.left = `${Math.min(window.innerWidth - mw - 8, Math.max(8, clientX))}px`;
        menu.style.top = `${Math.min(window.innerHeight - mh - 8, Math.max(8, clientY))}px`;
    }

    function updateDrawBanner() {
        const banner = document.getElementById('map-draw-banner');
        const info = document.getElementById('map-draw-info');
        const saveBtn = document.getElementById('map-draw-save');
        const undoBtn = document.getElementById('map-draw-undo');
        if (!banner) return;
        if (!drawMode) {
            banner.classList.remove('open');
            return;
        }
        banner.classList.add('open');
        if (drawMode === 'new-area') {
            if (info) info.textContent = `Mapeando área: ${drawPoints.length} ponto(s). Clique para adicionar e clique no ponto de origem para fechar.`;
            if (saveBtn) saveBtn.style.display = 'none';
            if (undoBtn) undoBtn.style.display = 'inline-flex';
        } else {
            if (info) info.textContent = `Editando vértices da área: arraste os pontos e clique em Salvar.`;
            if (saveBtn) saveBtn.style.display = 'inline-flex';
            if (undoBtn) undoBtn.style.display = 'none';
        }
    }

    function redrawActivePolygon() {
        drawLayerGroup.clearLayers();
        if (drawPoints.length === 0) return;

        if (drawMode === 'edit-area') {
            drawPolyline = L.polygon(drawPoints, { color: '#22d3ee', fillColor: '#22d3ee', fillOpacity: 0.2, weight: 2.5, dashArray: '6 4' }).addTo(drawLayerGroup);
            drawPoints.forEach((pt, idx) => {
                const vm = L.marker(pt, {
                    draggable: true,
                    icon: L.divIcon({
                        className: '',
                        html: `<div style="width:14px;height:14px;border-radius:50%;background:${idx === 0 ? '#22d3ee' : '#f1f5f9'};border:2px solid #060810;box-shadow:0 0 8px rgba(34,211,238,0.8);"></div>`,
                        iconSize: [14, 14], iconAnchor: [7, 7],
                    }),
                }).addTo(drawLayerGroup);
                vm.on('drag', (ev) => {
                    const ll = ev.target.getLatLng();
                    drawPoints[idx] = [ll.lat, ll.lng];
                    drawPolyline.setLatLngs(drawPoints);
                });
                drawVertexMarkers.push(vm);
            });
            return;
        }

        drawPolyline = L.polyline(drawPoints, { color: '#22d3ee', weight: 2.5, dashArray: '6 4' }).addTo(drawLayerGroup);
        drawPoints.forEach((pt, idx) => {
            if (idx === 0) {
                drawOriginMarker = L.circleMarker(pt, {
                    radius: 9, color: '#ffffff', weight: 2, fillColor: '#22d3ee', fillOpacity: 1,
                }).addTo(drawLayerGroup);
                drawOriginMarker.bindTooltip('Origem — clique aqui para fechar a área');
                drawOriginMarker.on('click', (ev) => {
                    L.DomEvent.stopPropagation(ev);
                    if (drawPoints.length >= 3) finishNewAreaDrawing();
                });
            } else {
                L.circleMarker(pt, {
                    radius: 5, color: '#060810', weight: 1.5, fillColor: '#f1f5f9', fillOpacity: 1,
                }).addTo(drawLayerGroup);
            }
        });
    }

    function startAreaDrawing(firstLatLng) {
        cancelDrawMode();
        drawMode = 'new-area';
        drawPoints = [[firstLatLng.lat, firstLatLng.lng]];
        map.getContainer().style.cursor = 'crosshair';
        redrawActivePolygon();
        updateDrawBanner();
    }

    function startAreaVertexEdit(areaItem) {
        cancelDrawMode();
        drawMode = 'edit-area';
        drawEditingAreaId = areaItem.id;
        drawPoints = (areaItem.data_json?.points || []).map(p => [p[0], p[1]]);
        renderAll();
        redrawActivePolygon();
        updateDrawBanner();
    }

    function finishNewAreaDrawing() {
        const pts = drawPoints.map(p => [Number(p[0].toFixed(6)), Number(p[1].toFixed(6))]);
        cancelDrawMode();
        openAreaModal(null, pts);
    }

    function cancelDrawMode() {
        drawMode = null;
        drawPoints = [];
        drawEditingAreaId = null;
        drawPolyline = null;
        drawRubber = null;
        drawOriginMarker = null;
        drawVertexMarkers = [];
        if (drawLayerGroup) drawLayerGroup.clearLayers();
        if (map) map.getContainer().style.cursor = '';
        updateDrawBanner();
        renderAll();
    }

    function openPlaceModal(existingItem, latlng) {
        const modal = document.getElementById('map-place-modal');
        if (!modal) return;
        const d = existingItem?.data_json || {};
        document.getElementById('pm-title').textContent = existingItem ? 'Editar Local' : 'Adicionar Local';
        document.getElementById('pm-id').value = existingItem?.id || '';
        document.getElementById('pm-name').value = existingItem?.name || '';
        document.getElementById('pm-desc').value = d.description || '';
        document.getElementById('pm-lat').value = Number(d.lat ?? latlng?.lat ?? 0).toFixed(6);
        document.getElementById('pm-lon').value = Number(d.lon ?? latlng?.lng ?? 0).toFixed(6);
        document.getElementById('pm-radius').value = d.radius_m ?? 100;
        document.getElementById('pm-color').value = d.color || '#22d3ee';
        document.getElementById('pm-notify').checked = !!d.notify_on_enter;

        const chosenIcon = d.icon || '📍';
        const picker = document.getElementById('pm-icon-picker');
        picker.innerHTML = ICONS.map(ic => `<button type="button" class="icon-chip${ic === chosenIcon ? ' active' : ''}" data-icon="${ic}">${ic}</button>`).join('');
        picker.querySelectorAll('.icon-chip').forEach(btn => {
            btn.onclick = () => {
                picker.querySelectorAll('.icon-chip').forEach(x => x.classList.remove('active'));
                btn.classList.add('active');
            };
        });
        const sw = document.getElementById('pm-color-swatches');
        sw.innerHTML = QUICK_COLORS.map(c => `<button type="button" class="color-swatch" style="background:${c};" data-c="${c}"></button>`).join('');
        sw.querySelectorAll('.color-swatch').forEach(b => b.onclick = () => document.getElementById('pm-color').value = b.dataset.c);

        modal.classList.add('open');
    }

    function openAreaModal(existingItem, newPoints = null) {
        const modal = document.getElementById('map-area-modal');
        if (!modal) return;
        const d = existingItem?.data_json || {};
        modal._pendingPoints = newPoints || d.points || [];
        document.getElementById('am-title').textContent = existingItem ? 'Editar Área' : 'Salvar Área Mapeada';
        document.getElementById('am-id').value = existingItem?.id || '';
        document.getElementById('am-name').value = existingItem?.name || '';
        document.getElementById('am-desc').value = d.description || '';
        document.getElementById('am-color').value = d.color || '#6366f1';
        document.getElementById('am-opacity').value = d.opacity ?? 0.22;
        document.getElementById('am-notify').checked = d.notify_on_enter !== undefined ? !!d.notify_on_enter : true;
        document.getElementById('am-edit-vertices').style.display = existingItem ? 'inline-flex' : 'none';
        modal.classList.add('open');
    }

    function wireModals() {
        document.getElementById('pm-cancel')?.addEventListener('click', () => document.getElementById('map-place-modal').classList.remove('open'));
        document.getElementById('pm-save')?.addEventListener('click', () => {
            const id = document.getElementById('pm-id').value;
            const name = document.getElementById('pm-name').value.trim();
            if (!name) { toast('Informe o nome do local.', true); return; }
            const icon = document.querySelector('#pm-icon-picker .icon-chip.active')?.dataset.icon || '📍';
            const data_json = {
                lat: parseFloat(document.getElementById('pm-lat').value),
                lon: parseFloat(document.getElementById('pm-lon').value),
                description: document.getElementById('pm-desc').value.trim(),
                radius_m: Math.max(0, Math.min(5000, parseInt(document.getElementById('pm-radius').value, 10) || 0)),
                color: document.getElementById('pm-color').value || '#22d3ee',
                icon,
                notify_on_enter: document.getElementById('pm-notify').checked,
            };
            document.getElementById('map-place-modal').classList.remove('open');
            const existing = id ? items.find(x => x.id === id) : null;
            if (existing) {
                existing.name = name;
                existing.data_json = data_json;
                persistUpsert(existing);
                toast(`Local "${name}" atualizado.`);
            } else {
                const newItem = { id: uid(), remoteId: null, kind: 'place', name, data_json };
                items.push(newItem);
                persistUpsert(newItem);
                toast(`Local "${name}" adicionado.`);
            }
        });

        document.getElementById('am-cancel')?.addEventListener('click', () => document.getElementById('map-area-modal').classList.remove('open'));
        document.getElementById('am-edit-vertices')?.addEventListener('click', () => {
            const id = document.getElementById('am-id').value;
            const existing = items.find(x => x.id === id);
            document.getElementById('map-area-modal').classList.remove('open');
            if (existing) startAreaVertexEdit(existing);
        });
        document.getElementById('am-save')?.addEventListener('click', () => {
            const modal = document.getElementById('map-area-modal');
            const id = document.getElementById('am-id').value;
            const name = document.getElementById('am-name').value.trim();
            if (!name) { toast('Informe o nome da área.', true); return; }
            const data_json = {
                description: document.getElementById('am-desc').value.trim(),
                color: document.getElementById('am-color').value || '#6366f1',
                opacity: Math.max(0.05, Math.min(0.8, parseFloat(document.getElementById('am-opacity').value) || 0.22)),
                notify_on_enter: document.getElementById('am-notify').checked,
                points: modal._pendingPoints || [],
            };
            modal.classList.remove('open');
            const existing = id ? items.find(x => x.id === id) : null;
            if (existing) {
                existing.name = name;
                existing.data_json = { ...(existing.data_json || {}), ...data_json };
                persistUpsert(existing);
                toast(`Área "${name}" atualizada.`);
            } else {
                const newItem = { id: uid(), remoteId: null, kind: 'area', name, data_json };
                items.push(newItem);
                persistUpsert(newItem);
                toast(`Área "${name}" mapeada.`);
            }
        });

        document.getElementById('map-draw-undo')?.addEventListener('click', () => {
            if (drawMode !== 'new-area') return;
            if (drawPoints.length > 1) {
                drawPoints.pop();
                redrawActivePolygon();
                updateDrawBanner();
            } else {
                cancelDrawMode();
            }
        });
        document.getElementById('map-draw-cancel')?.addEventListener('click', cancelDrawMode);
        document.getElementById('map-draw-save')?.addEventListener('click', () => {
            if (drawMode === 'edit-area' && drawEditingAreaId) {
                const existing = items.find(x => x.id === drawEditingAreaId);
                if (existing) {
                    existing.data_json.points = drawPoints.map(p => [Number(p[0].toFixed(6)), Number(p[1].toFixed(6))]);
                    persistUpsert(existing);
                    toast(`Perímetro de "${existing.name}" salvo.`);
                }
            }
            cancelDrawMode();
        });
    }

    function init(leafletMap, baseApiUrl, userSession) {
        if (!leafletMap) return;
        map = leafletMap;
        apiUrl = baseApiUrl || '';
        session = userSession || null;
        layerGroup = L.layerGroup().addTo(map);
        drawLayerGroup = L.layerGroup().addTo(map);

        map.on('contextmenu', (ev) => {
            if (drawMode) { cancelDrawMode(); return; }
            ev.originalEvent.preventDefault();
            openCtxMenu(ev.originalEvent.clientX, ev.originalEvent.clientY, ev.latlng, null, null);
        });
        map.on('click', (ev) => {
            closeCtxMenu();
            if (drawMode !== 'new-area') return;
            if (drawPoints.length >= 3) {
                const origPx = map.latLngToContainerPoint(drawPoints[0]);
                const curPx = map.latLngToContainerPoint(ev.latlng);
                if (origPx.distanceTo(curPx) <= 18) {
                    finishNewAreaDrawing();
                    return;
                }
            }
            drawPoints.push([ev.latlng.lat, ev.latlng.lng]);
            redrawActivePolygon();
            updateDrawBanner();
        });
        map.on('mousemove', (ev) => {
            if (drawMode !== 'new-area' || drawPoints.length === 0) return;
            const lastPt = drawPoints[drawPoints.length - 1];
            if (!drawRubber) {
                drawRubber = L.polyline([lastPt, [ev.latlng.lat, ev.latlng.lng]], { color: '#22d3ee', weight: 1.5, dashArray: '4 4', opacity: 0.7 }).addTo(drawLayerGroup);
            } else {
                drawRubber.setLatLngs([lastPt, [ev.latlng.lat, ev.latlng.lng]]);
            }
        });

        document.addEventListener('click', (e) => {
            if (!e.target.closest('#map-ctx-menu')) closeCtxMenu();
        });
        document.addEventListener('keydown', (e) => {
            if (e.key === 'Escape') {
                closeCtxMenu();
                if (drawMode) cancelDrawMode();
                document.getElementById('map-place-modal')?.classList.remove('open');
                document.getElementById('map-area-modal')?.classList.remove('open');
            }
        });

        wireModals();
        loadLocal();
        renderAll();
        updatePushButton();
        syncFromServer();
    }

    window.MapGeofence = {
        init,
        checkVehiclePosition,
        togglePushAlerts,
        editPlace: (id) => { const it = items.find(x => x.id === id); if (it) openPlaceModal(it, null); },
        editArea: (id) => { const it = items.find(x => x.id === id); if (it) openAreaModal(it); },
        deleteItem: (id) => {
            const it = items.find(x => x.id === id);
            if (it && confirm(`Excluir "${it.name}"?`)) persistDelete(it);
        },
    };
})();

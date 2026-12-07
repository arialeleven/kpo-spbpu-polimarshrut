
        "use strict";
        THREE.ColorManagement.legacyMode = false;
        const D = window.CAMPUS_DATA;
        const Q = D.q;
        const HALF = D.size / 2;

        let currentSchedule = [];
        let currentGroup = PolyApi.loadSavedGroups().find(g => g.id === PolyApi.getActiveGroupId()) || PolyApi.loadSavedGroups()[0];
        let currentDateIso = new Date().toISOString().slice(0, 10);
        let activeFetchController = null;
        let searchTimer = null;

        const PAL = {
            light: {
                ground: '#efece6',
                resid: '#ebe8e2',
                indus: '#e8e5e0',
                grass: '#d6ebc7',
                park: '#cbe5bc',
                forest: '#b5d8a5',
                water: '#a5d2f4',
                pitch: '#bde0ab',
                track: '#e8bba4',
                parking: '#e3e1dc',
                road: '#ffffff',
                casing: '#e0dcd5',
                path: '#faf8f3',
                rail: '#b8b3ab',
                bld: '#f3f1ec',
                campus: '#efd2aa',
                sel: '#ffc58a',
                from: '#a6dcb7',
                to: '#ffb4a6',
                hemiSky: '#ffffff',
                hemiGround: '#cfc8bc',
                hemi: 0.62,
                sun: 0.95,
                fog: '#e9eef2',
                shadow: 0.22
            },
            dark: {
                ground: '#26282c',
                resid: '#292b30',
                indus: '#27292d',
                grass: '#283329',
                park: '#28352b',
                forest: '#25322a',
                water: '#1f3a52',
                pitch: '#2c3b2b',
                track: '#4a3732',
                parking: '#2f3135',
                road: '#454852',
                casing: '#1d1f23',
                path: '#383b42',
                rail: '#575a62',
                bld: '#4a4d55',
                campus: '#8a7154',
                sel: '#c98a4a',
                from: '#3f7d58',
                to: '#9c4b42',
                hemiSky: '#9fb3d1',
                hemiGround: '#2a2a2e',
                hemi: 0.75,
                sun: 0.35,
                fog: '#1b1f26',
                shadow: 0.35
            }
        };

        const isDark = () =>
            document.documentElement.dataset.theme === 'dark' ||
            (document.documentElement.dataset.theme !== 'light' && matchMedia('(prefers-color-scheme: dark)').matches);

        let P = isDark() ? PAL.dark : PAL.light;

        const X = v => v * Q - HALF;
        const Z = v => v * Q - HALF;
        const pts = flat => {
            const o = [];
            for (let i = 0; i < flat.length; i += 2) {
                o.push([X(flat[i]), Z(flat[i + 1])]);
            }
            return o;
        };

        const stage = document.getElementById('stage');
        const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true, powerPreference: 'high-performance' });
        renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
        renderer.setSize(innerWidth, innerHeight);
        renderer.shadowMap.enabled = true;
        renderer.shadowMap.type = THREE.PCFSoftShadowMap;
        renderer.outputEncoding = THREE.sRGBEncoding;
        stage.appendChild(renderer.domElement);

        const scene = new THREE.Scene();
        scene.fog = new THREE.Fog(P.fog, 4200, 9500);
        const camera = new THREE.PerspectiveCamera(38, innerWidth / innerHeight, 10, 12000);
        const controls = new THREE.MapControls(camera, renderer.domElement);
        controls.enableDamping = true;
        controls.dampingFactor = 0.09;
        controls.screenSpacePanning = false;
        controls.minDistance = 70;
        controls.maxDistance = 4200;
        controls.maxPolarAngle = 1.22;
        controls.zoomSpeed = 1.1;

        const hemi = new THREE.HemisphereLight(P.hemiSky, P.hemiGround, P.hemi);
        scene.add(hemi);

        const sun = new THREE.DirectionalLight(0xffffff, P.sun);
        sun.position.set(-900, 1400, 700);
        sun.castShadow = true;
        const SM = innerWidth < 760 ? 2048 : 4096;
        sun.shadow.mapSize.set(SM, SM);
        Object.assign(sun.shadow.camera, {
            left: -1600,
            right: 1600,
            top: 1600,
            bottom: -1600,
            near: 100,
            far: 4200
        });
        sun.shadow.bias = -0.0006;
        sun.shadow.normalBias = 0.6;
        scene.add(sun);
        scene.add(sun.target);

        const mats = {};
        const LAYER = {
            ground: -20,
            resid: -19,
            indus: -18,
            grass: -17,
            park: -16,
            forest: -15,
            parking: -14,
            pitch: -13,
            track: -12,
            water: -11,
            casing: -10,
            road: -9,
            path: -8,
            rail: -7
        };

        function layered(mesh, key) {
            mesh.renderOrder = LAYER[key];
            mesh.material.depthWrite = false;
            return mesh;
        }

        function mat(key, opts = {}) {
            const { tag, ...rest } = opts;
            const m = new THREE.MeshLambertMaterial(Object.assign({ color: new THREE.Color(P[key]) }, rest));
            m.userData.key = key;
            mats[key + (tag || '')] = m;
            return m;
        }

        const ground = new THREE.Mesh(new THREE.PlaneGeometry(D.size + 4000, D.size + 4000), mat('ground'));
        ground.rotation.x = -Math.PI / 2;
        ground.receiveShadow = true;
        layered(ground, 'ground');
        scene.add(ground);

        function shapeOf(o, holes) {
            const s = new THREE.Shape(pts(o).map(([x, z]) => new THREE.Vector2(x, -z)));
            for (const h of holes || []) {
                s.holes.push(new THREE.Path(pts(h).map(([x, z]) => new THREE.Vector2(x, -z))));
            }
            return s;
        }

        function mergeGeoms(list, withColor) {
            let n = 0;
            for (const g of list) {
                n += g.attributes.position.count;
            }
            const pos = new Float32Array(n * 3);
            const nor = new Float32Array(n * 3);
            const col = withColor ? new Float32Array(n * 3) : null;
            let o = 0;
            for (const g of list) {
                pos.set(g.attributes.position.array, o * 3);
                nor.set(g.attributes.normal.array, o * 3);
                if (col) {
                    col.set(g.attributes.color.array, o * 3);
                }
                o += g.attributes.position.count;
                g.dispose();
            }
            const m = new THREE.BufferGeometry();
            m.setAttribute('position', new THREE.BufferAttribute(pos, 3));
            m.setAttribute('normal', new THREE.BufferAttribute(nor, 3));
            if (col) {
                m.setAttribute('color', new THREE.BufferAttribute(col, 3));
            }
            m.computeBoundingSphere();
            return m;
        }

        const AREA_Y = {
            resid: 0.02,
            indus: 0.03,
            grass: 0.06,
            park: 0.08,
            forest: 0.1,
            parking: 0.12,
            pitch: 0.14,
            track: 0.16,
            water: 0.18
        };

        {
            const by = {};
            for (const a of D.areas) {
                try {
                    const g = new THREE.ShapeGeometry(shapeOf(a.o, a.i)).toNonIndexed();
                    g.rotateX(-Math.PI / 2);
                    g.translate(0, AREA_Y[a.t], 0);
                    (by[a.t] = by[a.t] || []).push(g);
                } catch (e) {
                }
            }
            for (const t in by) {
                const m = new THREE.Mesh(mergeGeoms(by[t]), mat(t));
                m.receiveShadow = true;
                layered(m, t);
                scene.add(m);
            }
        }

        function ribbonInto(arr, line, w, y) {
            const h = w / 2;
            for (let i = 0; i < line.length - 1; i++) {
                const [x1, z1] = line[i];
                const [x2, z2] = line[i + 1];
                const dx = x2 - x1;
                const dz = z2 - z1;
                const L = Math.hypot(dx, dz);
                if (L < 0.01) {
                    continue;
                }
                const nx = -dz / L * h;
                const nz = dx / L * h;
                arr.push(
                    x1 + nx, y, z1 + nz,
                    x2 + nx, y, z2 + nz,
                    x1 - nx, y, z1 - nz,
                    x2 + nx, y, z2 + nz,
                    x2 - nx, y, z2 - nz,
                    x1 - nx, y, z1 - nz
                );
            }
            const seg = w > 6 ? 10 : 6;
            const start = line.length > 2 ? 1 : 0;
            const end = line.length - (line.length > 2 ? 1 : 0);
            for (let i = start; i < end; i++) {
                if (line.length <= 2 && w < 6) {
                    break;
                }
                const [cx, cz] = line[i];
                for (let k = 0; k < seg; k++) {
                    const a1 = k / seg * Math.PI * 2;
                    const a2 = (k + 1) / seg * Math.PI * 2;
                    arr.push(
                        cx, y, cz,
                        cx + Math.cos(a2) * h, y, cz + Math.sin(a2) * h,
                        cx + Math.cos(a1) * h, y, cz + Math.sin(a1) * h
                    );
                }
            }
        }

        function flatMesh(arr, key, receive = true) {
            const g = new THREE.BufferGeometry();
            g.setAttribute('position', new THREE.Float32BufferAttribute(arr, 3));
            const n = new Float32Array(arr.length);
            for (let i = 1; i < n.length; i += 3) {
                n[i] = 1;
            }
            g.setAttribute('normal', new THREE.BufferAttribute(n, 3));
            const m = new THREE.Mesh(g, mat(key));
            m.receiveShadow = receive;
            layered(m, key);
            scene.add(m);
            return m;
        }

        const ROADW = {
            primary: 17,
            primary_link: 9,
            secondary: 14,
            secondary_link: 8,
            tertiary: 11,
            tertiary_link: 7,
            residential: 7,
            unclassified: 7,
            living_street: 6,
            service: 4.5,
            track: 3.5,
            pedestrian: 5,
            footway: 2.2,
            path: 1.8,
            cycleway: 2.2,
            steps: 2.4,
            corridor: 2,
            motorway: 20,
            trunk: 20,
            trunk_link: 9
        };
        const PATHS = new Set(['footway', 'path', 'cycleway', 'steps', 'pedestrian', 'corridor', 'track']);

        {
            const casing = [];
            const road = [];
            const path = [];
            for (const r of D.roads) {
                const w = ROADW[r.t];
                if (!w) {
                    continue;
                }
                const line = pts(r.p);
                if (PATHS.has(r.t)) {
                    ribbonInto(path, line, w, 0.3);
                } else {
                    ribbonInto(casing, line, w + 2.2, 0.22);
                    ribbonInto(road, line, w, 0.26);
                }
            }
            flatMesh(casing, 'casing');
            flatMesh(road, 'road');
            flatMesh(path, 'path');

            const rails = [];
            for (const r of D.rails) {
                ribbonInto(rails, pts(r), 1.4, 0.34);
            }
            flatMesh(rails, 'rail');
        }

        const campusById = Object.fromEntries(D.campus.map(c => [c.id, c]));
        const buildingOwner = {};
        for (const c of D.campus) {
            for (const i of c.b) {
                (buildingOwner[i] = buildingOwner[i] || []).push(c.id);
            }
        }

        function extrude(b) {
            const h = Math.max(2, b.h - (b.m || 0));
            const g = new THREE.ExtrudeGeometry(shapeOf(b.o, b.i), {
                depth: h,
                bevelEnabled: false,
                curveSegments: 1
            });
            g.rotateX(-Math.PI / 2);
            g.translate(0, b.m || 0, 0);
            const p = g.attributes.position;
            const nrm = g.attributes.normal;
            const col = new Float32Array(p.count * 3);
            for (let i = 0; i < p.count; i++) {
                const y = p.getY(i);
                const up = nrm.getY(i) > 0.5;
                const s = up ? 1.04 : 0.80 + 0.20 * Math.min(1, y / 14);
                col[i * 3] = col[i * 3 + 1] = col[i * 3 + 2] = s;
            }
            g.setAttribute('color', new THREE.BufferAttribute(col, 3));
            g.deleteAttribute('uv');
            return g;
        }

        const campusMeshes = {};
        {
            const ctx = [];
            const groups = {};
            D.buildings.forEach((b, i) => {
                let g;
                try {
                    g = extrude(b);
                } catch (e) {
                    return;
                }
                const own = buildingOwner[i];
                if (own) {
                    const k = own.join('+');
                    (groups[k] = groups[k] || []).push(g);
                } else {
                    ctx.push(g);
                }
            });
            const cm = new THREE.Mesh(mergeGeoms(ctx, true), mat('bld', { vertexColors: true }));
            cm.castShadow = cm.receiveShadow = true;
            scene.add(cm);

            for (const k in groups) {
                const m = new THREE.Mesh(mergeGeoms(groups[k], true), mat('campus', { vertexColors: true, tag: k }));
                m.castShadow = m.receiveShadow = true;
                m.userData.owners = k.split('+');
                scene.add(m);
                for (const id of m.userData.owners) {
                    campusMeshes[id] = m;
                }
            }
        }

        const stad = campusById.stad;

        const G = (() => {
            const n = D.graph.n.length / 2;
            const xs = new Float64Array(n);
            const zs = new Float64Array(n);
            for (let i = 0; i < n; i++) {
                xs[i] = X(D.graph.n[2 * i]);
                zs[i] = Z(D.graph.n[2 * i + 1]);
            }
            const adj = Array.from({ length: n }, () => []);
            const e = D.graph.e;
            for (let i = 0; i < e.length; i += 2) {
                const a = e[i];
                const b = e[i + 1];
                const L = Math.hypot(xs[a] - xs[b], zs[a] - zs[b]);
                adj[a].push(b, L, 0);
                adj[b].push(a, L, 0);
            }
            return { n, xs, zs, adj };
        })();

        const WALK = 80 / 60;
        const LINE1 = ['Площадь Мужества', 'Политехническая', 'Академическая'];
        const METRO_ENTRY = 75;
        const METRO_WAIT = 150;
        const METRO_HOP = 140;
        const METRO_EXIT = 60;
        const metroNodes = [];

        for (const m of D.metro) {
            for (const e of m.ent) {
                if (e[2] != null) {
                    metroNodes.push({ node: e[2], st: LINE1.indexOf(m.name), name: m.name });
                }
            }
        }

        function route(from, to, allowMetro) {
            const n = G.n;
            const dist = new Float64Array(n).fill(Infinity);
            const prev = new Int32Array(n).fill(-1);
            const how = new Int8Array(n);
            const heap = [[0, from]];
            dist[from] = 0;

            const push = (d, v) => {
                heap.push([d, v]);
                let i = heap.length - 1;
                while (i > 0) {
                    const p = (i - 1) >> 1;
                    if (heap[p][0] <= heap[i][0]) {
                        break;
                    }
                    [heap[p], heap[i]] = [heap[i], heap[p]];
                    i = p;
                }
            };

            const pop = () => {
                const top = heap[0];
                const last = heap.pop();
                if (heap.length) {
                    heap[0] = last;
                    let i = 0;
                    for (;;) {
                        const l = 2 * i + 1;
                        const r = l + 1;
                        let m = i;
                        if (l < heap.length && heap[l][0] < heap[m][0]) {
                            m = l;
                        }
                        if (r < heap.length && heap[r][0] < heap[m][0]) {
                            m = r;
                        }
                        if (m === i) {
                            break;
                        }
                        [heap[m], heap[i]] = [heap[i], heap[m]];
                        i = m;
                    }
                }
                return top;
            };

            const metroAt = {};
            for (const mn of metroNodes) {
                (metroAt[mn.node] = metroAt[mn.node] || []).push(mn);
            }

            while (heap.length) {
                const [d, u] = pop();
                if (d > dist[u]) {
                    continue;
                }
                if (u === to) {
                    break;
                }
                const a = G.adj[u];
                for (let i = 0; i < a.length; i += 3) {
                    const v = a[i];
                    const nd = d + a[i + 1] / WALK;
                    if (nd < dist[v]) {
                        dist[v] = nd;
                        prev[v] = u;
                        how[v] = 0;
                        push(nd, v);
                    }
                }
                if (allowMetro && metroAt[u]) {
                    for (const s of metroAt[u]) {
                        for (const t of metroNodes) {
                            if (t.st === s.st || t.st < 0 || s.st < 0) {
                                continue;
                            }
                            const nd = d + METRO_ENTRY + METRO_WAIT + METRO_HOP * Math.abs(t.st - s.st) + METRO_EXIT;
                            if (nd < dist[t.node]) {
                                dist[t.node] = nd;
                                prev[t.node] = u;
                                how[t.node] = 1;
                                push(nd, t.node);
                            }
                        }
                    }
                }
            }

            if (!isFinite(dist[to])) {
                return null;
            }

            const nodes = [];
            for (let v = to; v !== -1; v = prev[v]) {
                nodes.push(v);
            }
            nodes.reverse();

            const legs = [];
            let cur = { mode: 'walk', nodes: [nodes[0]], m: 0 };
            for (let i = 1; i < nodes.length; i++) {
                const v = nodes[i];
                const mode = how[v] ? 'metro' : 'walk';
                if (mode !== cur.mode) {
                    if (cur.nodes.length > 1 || cur.mode === 'metro') {
                        legs.push(cur);
                    }
                    cur = { mode, nodes: [nodes[i - 1]], m: 0 };
                }
                cur.nodes.push(v);
                if (mode === 'walk') {
                    cur.m += Math.hypot(G.xs[v] - G.xs[nodes[i - 1]], G.zs[v] - G.zs[nodes[i - 1]]);
                }
            }
            legs.push(cur);

            for (const l of legs) {
                if (l.mode === 'metro') {
                    const a = metroNodes.find(m => m.node === l.nodes[0]);
                    const b = metroNodes.find(m => m.node === l.nodes[l.nodes.length - 1]);
                    l.fromSt = a && a.name;
                    l.toSt = b && b.name;
                    l.hops = a && b ? Math.abs(a.st - b.st) : 1;
                }
            }

            const walkM = legs.filter(l => l.mode === 'walk').reduce((s, l) => s + l.m, 0);
            return { sec: dist[to], legs, walkM, nodes };
        }

        const toMin = s => Math.max(1, Math.round(s / 60));
        const fmtM = m => m >= 1000 ? (m / 1000).toFixed(1).replace('.', ',') + ' км' : Math.round(m / 10) * 10 + ' м';
        const hm = s => {
            const [h, m] = s.split(':').map(Number);
            return h * 60 + m;
        };

        const routeGroup = new THREE.Group();
        scene.add(routeGroup);

        const dashTex = (() => {
            const c = document.createElement('canvas');
            c.width = 64;
            c.height = 16;
            const x = c.getContext('2d');
            x.fillStyle = '#fff';
            x.beginPath();
            x.arc(16, 8, 6, 0, Math.PI * 2);
            x.fill();
            const t = new THREE.CanvasTexture(c);
            t.wrapS = THREE.RepeatWrapping;
            t.anisotropy = 4;
            return t;
        })();

        function routeRibbon(line, w, y, color, dashed) {
            const pos = [];
            const uv = [];
            let acc = 0;
            const h = w / 2;

            for (let i = 0; i < line.length - 1; i++) {
                const [x1, z1] = line[i];
                const [x2, z2] = line[i + 1];
                const L = Math.hypot(x2 - x1, z2 - z1);
                if (L < 0.01) {
                    continue;
                }
                const nx = -(z2 - z1) / L * h;
                const nz = (x2 - x1) / L * h;
                const u1 = acc / (w * 2.2);
                const u2 = (acc + L) / (w * 2.2);
                pos.push(
                    x1 + nx, y, z1 + nz,
                    x1 - nx, y, z1 - nz,
                    x2 + nx, y, z2 + nz,
                    x2 + nx, y, z2 + nz,
                    x1 - nx, y, z1 - nz,
                    x2 - nx, y, z2 - nz
                );
                uv.push(u1, 1, u1, 0, u2, 1, u2, 1, u1, 0, u2, 0);
                acc += L;
            }

            for (let i = 1; i < line.length - 1; i++) {
                const [cx, cz] = line[i];
                for (let k = 0; k < 10; k++) {
                    const a1 = k / 10 * Math.PI * 2;
                    const a2 = (k + 1) / 10 * Math.PI * 2;
                    pos.push(
                        cx, y, cz,
                        cx + Math.cos(a2) * h, y, cz + Math.sin(a2) * h,
                        cx + Math.cos(a1) * h, y, cz + Math.sin(a1) * h
                    );
                    uv.push(0, .5, 0, .5, 0, .5);
                }
            }

            const g = new THREE.BufferGeometry();
            g.setAttribute('position', new THREE.Float32BufferAttribute(pos, 3));
            g.setAttribute('uv', new THREE.Float32BufferAttribute(uv, 2));
            const m = new THREE.MeshBasicMaterial({
                color,
                transparent: !!dashed,
                map: dashed ? dashTex.clone() : null,
                depthWrite: !dashed,
                side: THREE.DoubleSide,
                fog: false
            });
            if (dashed) {
                m.map.needsUpdate = true;
                m.map.wrapS = THREE.RepeatWrapping;
            }
            const mesh = new THREE.Mesh(g, m);
            mesh.renderOrder = 5;
            return mesh;
        }

        let animTex = [];
        function showRoute(r) {
            routeGroup.clear();
            animTex = [];
            if (!r) {
                return;
            }
            const accent = getComputedStyle(document.documentElement).getPropertyValue('--accent').trim();
            const metroC = getComputedStyle(document.documentElement).getPropertyValue('--metro').trim();
            for (const l of r.legs) {
                const line = l.nodes.map(v => [G.xs[v], G.zs[v]]);
                if (l.mode === 'walk') {
                    routeGroup.add(routeRibbon(line, 9, 1.0, '#ffffff'));
                    routeGroup.add(routeRibbon(line, 6, 1.1, accent));
                    const dots = routeRibbon(line, 4.2, 1.2, '#ffffff', true);
                    dots.material.opacity = .9;
                    routeGroup.add(dots);
                    animTex.push(dots.material.map);
                } else {
                    const a = line[0];
                    const b = line[line.length - 1];
                    const N = 40;
                    const arc = [];
                    for (let i = 0; i <= N; i++) {
                        const t = i / N;
                        arc.push([a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, Math.sin(Math.PI * t) * 120 + 2]);
                    }
                    const curve = new THREE.CatmullRomCurve3(arc.map(([x, z, y]) => new THREE.Vector3(x, y, z)));
                    const tube = new THREE.Mesh(
                        new THREE.TubeGeometry(curve, 60, 4.5, 8, false),
                        new THREE.MeshBasicMaterial({ color: metroC, fog: false })
                    );
                    routeGroup.add(tube);
                }
            }
        }

        const labelsEl = document.getElementById('labels');
        const labels = [];
        function addLabel(el, x, y, z, opts = {}) {
            labelsEl.appendChild(el);
            const L = { el, v: new THREE.Vector3(x, y, z), ...opts };
            labels.push(L);
            return L;
        }

        const campusLabel = {};
        {
            const seen = {};
            for (const c of D.campus) {
                const key = c.b.length ? c.b.join(',') : c.id;
                if (seen[key]) {
                    seen[key].ids.push(c.id);
                    continue;
                }
                seen[key] = { ids: [c.id], c };
            }
            for (const key in seen) {
                const { ids, c } = seen[key];
                const p = c.id === 'stad' ? c.center : c.ent;
                let top = 0;
                for (const i of c.b) {
                    top = Math.max(top, D.buildings[i].h);
                }
                let cx = p[0] - HALF;
                let cz = p[1] - HALF;
                if (c.b.length) {
                    let sx = 0;
                    let sz = 0;
                    let n = 0;
                    for (const i of c.b) {
                        const o = D.buildings[i].o;
                        for (let k = 0; k < o.length; k += 2) {
                            sx += X(o[k]);
                            sz += Z(o[k + 1]);
                            n++;
                        }
                    }
                    cx = sx / n;
                    cz = sz / n;
                }
                const el = document.createElement('div');
                el.className = 'lbl';
                const abbr = ids.map(i => campusById[i].abbr).join(' · ');
                const name = ids.length > 1
                    ? ids.map(i => campusById[i].abbr).join('-й и ') + '-й учебные корпуса'
                    : c.name;
                el.innerHTML = `<div class="pill"><span class="dot">${abbr}</span><span class="nm">${name}</span></div>`;
                el.addEventListener('click', ev => {
                    ev.stopPropagation();
                    focusBuilding(ids[0]);
                });
                const L = addLabel(el, cx, top + 6, cz, { kind: 'campus', ids, always: false });
                for (const i of ids) {
                    campusLabel[i] = L;
                }
            }
        }

        for (const m of D.metro) {
            const p = m.ent[0] ? [m.ent[0][0], m.ent[0][1]] : m.pos;
            const el = document.createElement('div');
            el.className = 'lbl metro';
            el.innerHTML = `<div class="pill"><span class="dot">М</span><span>${m.name}</span></div>`;
            addLabel(el, p[0] - HALF, 14, p[1] - HALF, { kind: 'metro', always: true });
        }

        const stopLabels = [];
        for (const s of D.stops) {
            const el = document.createElement('div');
            el.className = 'lbl stop' + (s.type === 'tram' ? ' tram' : '');
            const routes = s.routes
                .map(r => r.split(':'))
                .reduce((o, [k, n]) => ((o[k] = o[k] || []).push(n), o), {});
            const RU = { bus: 'авт.', tram: 'трам.', trolleybus: 'тролл.', share_taxi: 'маршр.' };
            const txt = Object.entries(routes)
                .filter(([k]) => RU[k])
                .map(([k, v]) => RU[k] + ' ' + [...new Set(v)].join(', '))
                .join(' · ');
            el.innerHTML = `<div class="sd">${s.type === 'tram' ? 'Т' : 'А'}</div><div class="tip"><b>${s.name}</b>${txt ? '<br>' + txt : ''}</div>`;
            stopLabels.push(addLabel(el, s.pos[0] - HALF, 2, s.pos[1] - HALF, { kind: 'stop', always: true, maxDist: 850 }));
        }

        const tmpV = new THREE.Vector3();
        let showStops = true;
        let showAll = false;
        let activeIds = new Set();

        function updateLabels() {
            const w = innerWidth;
            const h = innerHeight;
            const camDist = camera.position.distanceTo(controls.target);
            for (const L of labels) {
                let vis = true;
                if (L.kind === 'stop') {
                    vis = showStops && camDist < (L.maxDist || 1e9);
                }
                if (L.kind === 'campus') {
                    vis = showAll || L.ids.some(i => activeIds.has(i)) || camDist < 900;
                }
                if (vis) {
                    tmpV.copy(L.v).project(camera);
                    if (tmpV.z > 1 || tmpV.x < -1.1 || tmpV.x > 1.1 || tmpV.y < -1.1 || tmpV.y > 1.1) {
                        vis = false;
                    } else {
                        const ty = L.kind === 'stop' ? '-50%' : '-100%';
                        L.el.style.transform = `translate(${(tmpV.x * .5 + .5) * w}px,${(-tmpV.y * .5 + .5) * h}px) translate(-50%,${ty})`;
                    }
                }
                L.el.classList.toggle('hidden', !vis);
            }
        }

        let fly = null;
        function flyTo(target, dist, polar = 0.9, azim = null, ms = 1100) {
            const from = { t: controls.target.clone(), p: camera.position.clone() };
            const sph = new THREE.Spherical().setFromVector3(camera.position.clone().sub(controls.target));
            const az = azim == null ? sph.theta : azim;
            const endP = new THREE.Vector3().setFromSpherical(new THREE.Spherical(dist, polar, az)).add(target);
            fly = {
                from,
                to: { t: target.clone(), p: endP },
                t0: performance.now(),
                ms: matchMedia('(prefers-reduced-motion: reduce)').matches ? 1 : ms
            };
        }

        function fitPoints(ps, pad = 1.35) {
            let x0 = Infinity;
            let x1 = -Infinity;
            let z0 = Infinity;
            let z1 = -Infinity;
            for (const [x, z] of ps) {
                x0 = Math.min(x0, x);
                x1 = Math.max(x1, x);
                z0 = Math.min(z0, z);
                z1 = Math.max(z1, z);
            }
            const c = new THREE.Vector3((x0 + x1) / 2, 0, (z0 + z1) / 2);
            const span = Math.max(x1 - x0, (z1 - z0) * camera.aspect, 160) * pad;
            const dist = span / (2 * Math.tan(THREE.MathUtils.degToRad(camera.fov / 2)) * camera.aspect) * 1.05 + 120;
            flyTo(offsetForPanel(c, Math.min(dist, 3800)), Math.min(dist, 3800), 0.85);
        }

        function offsetForPanel(c, dist) {
            const sph = new THREE.Spherical().setFromVector3(camera.position.clone().sub(controls.target));
            const right = new THREE.Vector3(Math.cos(sph.theta), 0, -Math.sin(sph.theta));
            const toward = new THREE.Vector3(Math.sin(sph.theta), 0, Math.cos(sph.theta));
            const out = c.clone();
            if (innerWidth > 760) {
                out.addScaledVector(right, -dist * 0.16);
            } else {
                out.addScaledVector(toward, dist * 0.26);
            }
            return out;
        }

        const listEl = document.getElementById('list');
        const cardSlot = document.getElementById('cardSlot');
        const ICON_WALK = '<svg class="ico" viewBox="0 0 16 16" fill="currentColor" aria-hidden="true"><circle cx="9" cy="2.6" r="1.6"/><path d="M7.4 5.2 5 6.6 4.2 9h1.5l.6-1.6.9-.5-.8 3.6L4.6 15h1.7l1.4-3.3 1.4 1.6V15h1.5v-2.3L9 10.9l.4-2 .8 1.1H12V8.6h-1.1L9.6 6.5c-.4-.6-1-.9-1.6-.9z"/></svg>';
        const ICON_M = '<svg class="ico" viewBox="0 0 16 16" aria-hidden="true"><circle cx="8" cy="8" r="7.5" fill="#d6262b"/><path d="M3.6 11.2 6 4.6l2 4 2-4 2.4 6.6h-1.4L9.8 7.7 8 11 6.2 7.7 5 11.2z" fill="#fff"/></svg>';
        const transitions = [];

        function nearStops(c, k = 3) {
            const p = c.center || c.ent;
            if (!p) {
                return [];
            }
            return D.stops
                .map(s => ({ s, d: Math.hypot(s.pos[0] - p[0], s.pos[1] - p[1]) }))
                .sort((a, b) => a.d - b.d)
                .slice(0, k)
                .filter(x => x.d < 600);
        }

        function nearMetro(c) {
            const p = c.center || c.ent;
            if (!p) {
                return null;
            }
            let best = null;
            for (const m of D.metro) {
                for (const e of m.ent) {
                    const d = Math.hypot(e[0] - p[0], e[1] - p[1]);
                    if (!best || d < best.d) {
                        best = { m, d };
                    }
                }
            }
            return best;
        }

        function esc(s) {
            return String(s ?? "")
                .replace(/&/g, "&amp;")
                .replace(/</g, "&lt;")
                .replace(/>/g, "&gt;")
                .replace(/"/g, "&quot;");
        }

        function formatHeaderDate(isoDate, fetchedAt) {
            const days = ['Воскресенье', 'Понедельник', 'Вторник', 'Среда', 'Четверг', 'Пятница', 'Суббота'];
            const months = ['января', 'февраля', 'марта', 'апреля', 'мая', 'июня', 'июля', 'августа', 'сентября', 'октября', 'ноября', 'ноября', 'декабря'];
            const monthsClean = ['января', 'февраля', 'марта', 'апреля', 'мая', 'июня', 'июля', 'августа', 'сентября', 'октября', 'ноября', 'декабря'];
            const d = new Date(isoDate + "T12:00:00");
            const base = `${days[d.getDay()]}, ${d.getDate()} ${monthsClean[d.getMonth()]}`;
            if (!fetchedAt) return base;
            const synced = new Date(fetchedAt);
            const hh = String(synced.getHours()).padStart(2, '0');
            const mm = String(synced.getMinutes()).padStart(2, '0');
            return `${base} · обновлено в ${hh}:${mm}`;
        }

        function renderSavedGroups() {
            const bar = document.getElementById('savedBar');
            const saved = PolyApi.loadSavedGroups();
            bar.innerHTML = saved.map(g => {
                const active = currentGroup && g.id === currentGroup.id ? ' active' : '';
                return `<div class="g-chip${active}" data-gid="${g.id}">
                    <span class="g-pick">${esc(g.name)}</span>
                    ${saved.length > 1 ? `<span class="del" data-del="${g.id}" title="Удалить группу">×</span>` : ''}
                </div>`;
            }).join('');

            bar.querySelectorAll('.g-chip').forEach(chip => {
                chip.addEventListener('click', ev => {
                    const delId = ev.target && ev.target.dataset && ev.target.dataset.del;
                    if (delId) {
                        ev.stopPropagation();
                        const updated = PolyApi.removeSavedGroup(Number(delId));
                        currentGroup = updated.find(g => g.id === PolyApi.getActiveGroupId()) || updated[0];
                        renderSavedGroups();
                        loadDay(currentGroup.id, currentDateIso);
                        return;
                    }
                    const gid = Number(chip.dataset.gid);
                    const found = PolyApi.loadSavedGroups().find(g => g.id === gid);
                    if (found) {
                        currentGroup = found;
                        PolyApi.setActiveGroupId(found.id);
                        renderSavedGroups();
                        loadDay(found.id, currentDateIso);
                    }
                });
            });
        }

        function renderEmptyOrError(message, isError = false) {
            transitions.length = 0;
            currentSchedule = [];
            showRoute(null);
            setActive([]);
            cardSlot.innerHTML = '';
            document.getElementById('sum').innerHTML = '';
            listEl.innerHTML = `<div class="state-box${isError ? ' err' : ''}">${esc(message)}</div>`;
        }

        function buildPanel(payload) {
            if (payload && payload.group) {
                currentGroup = payload.group;
                document.getElementById('groupTitle').textContent = `Группа ${payload.group.name}`;
            }
            document.getElementById('today').textContent = formatHeaderDate(currentDateIso, payload && payload.fetchedAt);

            const lessons = (payload && Array.isArray(payload.lessons)) ? payload.lessons : [];
            currentSchedule = lessons.map(l => ({
                start: l.start,
                end: l.end,
                subj: l.subject,
                type: l.type || '',
                teacher: l.teacher || '',
                b: PolyApi.resolveCampusId(l, campusById),
                room: l.room || ''
            }));

            transitions.length = 0;
            showRoute(null);
            cardSlot.innerHTML = '';

            if (currentSchedule.length === 0) {
                renderEmptyOrError('На выбранную дату занятий нет.');
                document.getElementById('today').textContent = formatHeaderDate(currentDateIso, payload && payload.fetchedAt);
                return;
            }

            let html = '';
            let totalWalk = 0;
            let totalSec = 0;
            const dayCampusIds = [];

            currentSchedule.forEach((p, i) => {
                const c = p.b ? campusById[p.b] : null;
                if (c) dayCampusIds.push(c.id);
                const whereHtml = c
                    ? `<span class="bchip">${esc(c.abbr)}</span>${esc(c.name)}${p.room ? ', ауд. ' + esc(p.room) : ''}`
                    : `${p.room ? 'Ауд. ' + esc(p.room) : 'Корпус не указан'}`;
                const meta = [p.type, p.teacher].filter(Boolean).join(' · ');

                html += `<button class="pair" data-i="${i}" data-b="${p.b || ''}">
                    <div class="time">${esc(p.start)}<span>${esc(p.end)}</span></div>
                    <div>
                        <div class="subj">${esc(p.subj)}</div>
                        <div class="where">${whereHtml}</div>
                        ${meta ? `<div class="alt">${esc(meta)}</div>` : ''}
                    </div>
                </button>`;

                const n = currentSchedule[i + 1];
                if (n) {
                    const a = p.b ? campusById[p.b] : null;
                    const b = n.b ? campusById[n.b] : null;
                    const brk = hm(n.start) - hm(p.end);

                    if (!a || !b) {
                        transitions.push({ r: null, walk: null, a, b, brk });
                        html += `<div class="gap"><div class="trans"><div class="brk">Перемена ${brk} мин · корпус не привязан к карте</div></div></div>`;
                        return;
                    }

                    const walk = route(a.node, b.node, false);
                    const best = route(a.node, b.node, true);
                    const useMetro = best && walk && best.legs.some(l => l.mode === 'metro') && walk.sec - best.sec > 120;
                    const r = useMetro ? best : walk;
                    transitions.push({ r, walk, a, b, brk });

                    if (!r) {
                        html += `<div class="gap"><div class="trans">Нет пути по дорожкам</div></div>`;
                        return;
                    }

                    const mins = toMin(r.sec);
                    const spare = brk - mins;
                    const pill = spare >= 3
                        ? `<span class="pill ok">запас ${spare} мин</span>`
                        : spare >= 0
                            ? `<span class="pill warn">впритык</span>`
                            : `<span class="pill bad">не успеть: −${-spare} мин</span>`;
                    const legs = r.legs
                        .map(l => l.mode === 'walk'
                            ? `<span class="leg">${ICON_WALK}${fmtM(l.m)}</span>`
                            : `<span class="leg m">М&nbsp;${l.fromSt} → ${l.toSt}</span>`)
                        .join('<span aria-hidden="true">›</span>');
                    const alt = useMetro
                        ? `<div class="alt">Пешком целиком — ${toMin(walk.sec)} мин, ${fmtM(walk.walkM)}</div>`
                        : '';
                    totalWalk += r.walkM;
                    totalSec += r.sec;

                    html += `<div class="gap">
                        <button class="trans" data-t="${transitions.length - 1}">
                            <div class="trow">
                                <div class="mode">${useMetro ? ICON_M : ICON_WALK}${mins} мин</div>
                                ${pill}
                            </div>
                            <div class="trow">
                                <div class="legs">${legs}</div>
                                <span class="brk">перемена ${brk} мин</span>
                            </div>
                            ${alt}
                        </button>
                    </div>`;
                }
            });

            listEl.innerHTML = html;
            setActive(dayCampusIds);
            document.getElementById('sum').innerHTML = `<span><b>${currentSchedule.length}</b> пар</span><span>пешком <b>${fmtM(totalWalk)}</b></span><span>в пути <b>${toMin(totalSec)} мин</b></span>`;
            listEl.querySelectorAll('.pair').forEach(el => {
                el.addEventListener('click', () => selectPair(+el.dataset.i));
            });
            listEl.querySelectorAll('.trans[data-t]').forEach(el => {
                el.addEventListener('click', () => selectTransition(+el.dataset.t));
            });
        }

        async function loadDay(groupId, dateIso) {
            if (activeFetchController) {
                activeFetchController.abort();
            }
            activeFetchController = new AbortController();
            listEl.innerHTML = '<div class="state-box">Загружаем расписание…</div>';
            cardSlot.innerHTML = '';
            showRoute(null);

            try {
                const data = await PolyApi.fetchDaySchedule(groupId, dateIso, activeFetchController.signal);
                buildPanel(data);
            } catch (err) {
                if (err.name === 'AbortError') return;
                if (err.status === 404) {
                    renderEmptyOrError('Группа не найдена в расписании СПбПУ.', true);
                } else {
                    renderEmptyOrError('Не удалось загрузить расписание (API ruz.spbstu.ru или сервер недоступен).', true);
                }
            }
        }

        function initSearchAndDateUi() {
            const searchInput = document.getElementById('groupSearch');
            const suggestBox = document.getElementById('suggestBox');
            const dateInput = document.getElementById('datePick');

            dateInput.value = currentDateIso;
            dateInput.addEventListener('change', () => {
                if (!dateInput.value) return;
                currentDateIso = dateInput.value;
                loadDay(currentGroup.id, currentDateIso);
            });

            searchInput.addEventListener('input', () => {
                clearTimeout(searchTimer);
                const q = searchInput.value.trim();
                if (q.length < 2) {
                    suggestBox.classList.remove('open');
                    suggestBox.innerHTML = '';
                    return;
                }
                searchTimer = setTimeout(async () => {
                    try {
                        const items = await PolyApi.searchGroups(q);
                        if (!Array.isArray(items) || items.length === 0) {
                            suggestBox.innerHTML = '<div class="state-box">Группы не найдены</div>';
                            suggestBox.classList.add('open');
                            return;
                        }
                        suggestBox.innerHTML = items.map(g =>
                            `<button type="button" class="sug-item" data-id="${g.id}" data-name="${esc(g.name)}" data-fac="${esc(g.faculty || '')}">
                                <span><b>${esc(g.name)}</b></span>
                                <span class="sug-fac">${esc(g.faculty || '')}</span>
                            </button>`
                        ).join('');
                        suggestBox.classList.add('open');

                        suggestBox.querySelectorAll('.sug-item').forEach(btn => {
                            btn.addEventListener('click', () => {
                                const picked = {
                                    id: Number(btn.dataset.id),
                                    name: btn.dataset.name,
                                    faculty: btn.dataset.fac
                                };
                                PolyApi.addSavedGroup(picked);
                                currentGroup = picked;
                                searchInput.value = '';
                                suggestBox.classList.remove('open');
                                renderSavedGroups();
                                loadDay(picked.id, currentDateIso);
                            });
                        });
                    } catch (e) {
                        suggestBox.innerHTML = '<div class="state-box err">Ошибка поиска групп</div>';
                        suggestBox.classList.add('open');
                    }
                }, 250);
            });

            document.addEventListener('click', ev => {
                if (!suggestBox.contains(ev.target) && ev.target !== searchInput) {
                    suggestBox.classList.remove('open');
                }
            });
        }

        function setActive(ids, from, to) {
            activeIds = new Set(ids);
            for (const id in campusMeshes) {
                const m = campusMeshes[id];
                const o = m.userData.owners;
                const key = o.includes(from)
                    ? 'from'
                    : o.includes(to)
                        ? 'to'
                        : o.some(i => activeIds.has(i))
                            ? 'sel'
                            : 'campus';
                m.material.color.set(P[key]);
                m.material.userData.state = key;
            }
            for (const id in campusLabel) {
                const el = campusLabel[id].el;
                const o = campusLabel[id].ids;
                el.classList.toggle('on', o.some(i => activeIds.has(i)));
                el.classList.toggle('from', o.includes(from));
                el.classList.toggle('to', o.includes(to));
            }
        }

        function buildingCenter(c) {
            if (c.center) {
                return [c.center[0] - HALF, c.center[1] - HALF];
            }
            let sx = 0;
            let sz = 0;
            let n = 0;
            for (const i of c.b) {
                const o = D.buildings[i].o;
                for (let k = 0; k < o.length; k += 2) {
                    sx += X(o[k]);
                    sz += Z(o[k + 1]);
                    n++;
                }
            }
            return n ? [sx / n, sz / n] : [c.ent[0] - HALF, c.ent[1] - HALF];
        }

        function showCard(c, extra = '') {
            const st = nearStops(c);
            const mt = nearMetro(c);
            const RU = { bus: 'авт.', tram: 'трам.', trolleybus: 'тролл.', share_taxi: 'маршр.' };
            const rows = [];
            if (mt) {
                rows.push(`<div><span class="d">${fmtM(mt.d)}</span><span>Метро «${mt.m.name}»</span></div>`);
            }
            for (const { s, d } of st) {
                const r = s.routes
                    .map(x => x.split(':'))
                    .filter(([k]) => RU[k])
                    .map(([k, n]) => RU[k] + ' ' + n);
                rows.push(`<div><span class="d">${fmtM(d)}</span><span>${s.name}${r.length ? ' — ' + [...new Set(r)].slice(0, 6).join(', ') : ''}</span></div>`);
            }
            cardSlot.innerHTML = `<div class="card"><h3>${c.name}</h3><div class="addr">${c.addr}${extra}</div>${rows.length ? `<div class="near">${rows.join('')}</div>` : ''}</div>`;
        }

        function selectPair(i) {
            const p = currentSchedule[i];
            if (!p) return;
            listEl.querySelectorAll('.pair,.trans').forEach(e => {
                e.classList.toggle('on', e.classList.contains('pair') && +e.dataset.i === i);
            });
            showRoute(null);
            const c = p.b ? campusById[p.b] : null;
            if (!c) {
                setActive([]);
                cardSlot.innerHTML = `<div class="card"><h3>${esc(p.subj)}</h3><div class="addr">${p.room ? 'Ауд. ' + esc(p.room) : 'Корпус не отмечен на карте кампуса'}</div></div>`;
                return;
            }
            setActive([p.b]);
            const [x, z] = buildingCenter(c);
            flyTo(offsetForPanel(new THREE.Vector3(x, 0, z), 520), 520, 0.95);
            showCard(c, p.room ? ` · ауд. ${p.room}` : '');
        }

        function selectTransition(t) {
            const T = transitions[t];
            if (!T || !T.r) {
                return;
            }
            listEl.querySelectorAll('.pair,.trans').forEach(e => {
                e.classList.toggle('on', e.classList.contains('trans') && +e.dataset.t === t);
            });
            setActive([T.a.id, T.b.id], T.a.id, T.b.id);
            showRoute(T.r);
            fitPoints(T.r.nodes.map(v => [G.xs[v], G.zs[v]]));
            cardSlot.innerHTML = '';
        }

        function focusBuilding(id) {
            const c = campusById[id];
            setActive([id]);
            showRoute(null);
            listEl.querySelectorAll('.pair,.trans').forEach(e => e.classList.remove('on'));
            const [x, z] = buildingCenter(c);
            flyTo(offsetForPanel(new THREE.Vector3(x, 0, z), 480), 480, 0.95);
            showCard(c);
        }

        const ray = new THREE.Raycaster();
        const mouse = new THREE.Vector2();
        let downAt = null;

        renderer.domElement.addEventListener('pointerdown', e => {
            downAt = [e.clientX, e.clientY];
        });

        renderer.domElement.addEventListener('pointerup', e => {
            if (!downAt || Math.hypot(e.clientX - downAt[0], e.clientY - downAt[1]) > 5) {
                return;
            }
            mouse.set(e.clientX / innerWidth * 2 - 1, -(e.clientY / innerHeight) * 2 + 1);
            ray.setFromCamera(mouse, camera);
            const hit = ray.intersectObjects(Object.values(campusMeshes), false)[0];
            if (hit) {
                focusBuilding(hit.object.userData.owners[0]);
            }
        });

        const tStops = document.getElementById('tStops');
        const tAll = document.getElementById('tAll');

        tStops.onclick = () => {
            showStops = !showStops;
            tStops.setAttribute('aria-pressed', showStops);
        };

        tAll.onclick = () => {
            showAll = !showAll;
            tAll.setAttribute('aria-pressed', showAll);
        };

        function overview() {
            flyTo(
                new THREE.Vector3(innerWidth > 760 ? -260 : 0, 0, 120),
                innerWidth > 760 ? 3000 : 3600,
                0.78,
                0
            );
        }

        document.getElementById('tReset').onclick = () => {
            showRoute(null);
            setActive([]);
            cardSlot.innerHTML = '';
            listEl.querySelectorAll('.on').forEach(e => e.classList.remove('on'));
            overview();
        };

        document.getElementById('bNorth').onclick = () => {
            const s = new THREE.Spherical().setFromVector3(camera.position.clone().sub(controls.target));
            flyTo(controls.target.clone(), s.radius, s.phi, 0, 600);
        };

        let flat = false;
        document.getElementById('b2d').onclick = e => {
            flat = !flat;
            e.currentTarget.textContent = flat ? '2D' : '3D';
            const s = new THREE.Spherical().setFromVector3(camera.position.clone().sub(controls.target));
            flyTo(controls.target.clone(), s.radius, flat ? 0.001 : 0.9, s.theta, 700);
        };

        function applyPalette() {
            P = isDark() ? PAL.dark : PAL.light;
            for (const k in mats) {
                const m = mats[k];
                const st = m.userData.state || m.userData.key;
                if (P[st]) {
                    m.color.set(P[st]);
                }
            }
            hemi.color.set(P.hemiSky);
            hemi.groundColor.set(P.hemiGround);
            hemi.intensity = P.hemi;
            sun.intensity = P.sun;
            scene.fog.color.set(P.fog);
        }

        matchMedia('(prefers-color-scheme: dark)').addEventListener('change', applyPalette);
        new MutationObserver(applyPalette).observe(document.documentElement, {
            attributes: true,
            attributeFilter: ['data-theme']
        });

        const needle = document.getElementById('needle');
        function frame(now) {
            if (fly) {
                let t = Math.min(1, (now - fly.t0) / fly.ms);
                const e = t < .5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
                controls.target.lerpVectors(fly.from.t, fly.to.t, e);
                camera.position.lerpVectors(fly.from.p, fly.to.p, e);
                if (t >= 1) {
                    fly = null;
                }
            }
            controls.update();
            for (const t of animTex) {
                t.offset.x -= 0.012;
            }
            const az = new THREE.Spherical().setFromVector3(camera.position.clone().sub(controls.target)).theta;
            needle.style.transform = `rotate(${THREE.MathUtils.radToDeg(az)}deg)`;
            renderer.render(scene, camera);
            updateLabels();
            requestAnimationFrame(frame);
        }

        addEventListener('resize', () => {
            camera.aspect = innerWidth / innerHeight;
            camera.updateProjectionMatrix();
            renderer.setSize(innerWidth, innerHeight);
        });

        camera.position.set(-260, 2400, 2000);
        controls.target.set(-260, 0, 120);
        initSearchAndDateUi();
        renderSavedGroups();
        document.getElementById('groupTitle').textContent = `Группа ${currentGroup.name}`;
        loadDay(currentGroup.id, currentDateIso);
        overview();
        requestAnimationFrame(frame);
        requestAnimationFrame(() => document.getElementById('loading').classList.add('done'));
    
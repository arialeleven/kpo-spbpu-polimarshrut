"use strict";

window.PolyApi = (() => {
    const STORAGE_KEY = "polymarshrut.savedGroups.v1";
    const ACTIVE_KEY = "polymarshrut.activeGroup.v1";
    const DEFAULT_GROUP = { id: 10001, name: "5130904/40104", faculty: "ИКНК" };

    // Сопоставление buildingId из API ruz.spbstu.ru с id объектов в data.js (D.campus)
    const BUILDING_ID_MAP = {
        1: "gz",
        2: "k1",
        3: "k2",
        4: "k3",
        5: "k4",
        6: "k5",
        7: "k6",
        9: "k9",
        10: "k10",
        11: "k11",
        15: "k15",
        16: "k16",
        17: "k17",
        18: "tvn",
        19: "imop",
        20: "nik",
        21: "him",
        22: "meh",
        23: "lab",
        24: "gk1",
        25: "gk2",
        26: "gb",
        27: "du",
        28: "sk",
        29: "stad",
        30: "noc",
        31: "rgclt",
        32: "fti",
        48: "k48",
        50: "k50"
    };

    function resolveCampusId(lesson, campusById) {
        if (lesson.buildingId != null) {
            const direct = BUILDING_ID_MAP[lesson.buildingId];
            if (direct && campusById[direct]) {
                return direct;
            }
            const byNum = "k" + lesson.buildingId;
            if (campusById[byNum]) {
                return byNum;
            }
        }
        const raw = ((lesson.building || "") + " " + (lesson.room || "")).toLowerCase();
        if (raw.includes("главн") || raw.includes("гз")) return "gz";
        if (raw.includes("ник")) return "nik";
        if (raw.includes("хим")) return "him";
        if (raw.includes("мех")) return "meh";
        if (raw.includes("гидро") && raw.includes("2")) return "gk2";
        if (raw.includes("гидро")) return "gk1";
        if (raw.includes("спорт") || raw.includes("ск")) return "sk";
        if (raw.includes("стад")) return "stad";
        const numMatch = raw.match(/(?:корпус|к\.?)\s*(\d+)/);
        if (numMatch && campusById["k" + numMatch[1]]) {
            return "k" + numMatch[1];
        }
        return null;
    }

    function loadSavedGroups() {
        try {
            const raw = localStorage.getItem(STORAGE_KEY);
            const list = raw ? JSON.parse(raw) : [];
            if (Array.isArray(list) && list.length > 0) {
                return list;
            }
        } catch (e) {
            // ignore corrupted storage
        }
        return [DEFAULT_GROUP];
    }

    function saveGroups(list) {
        localStorage.setItem(STORAGE_KEY, JSON.stringify(list.slice(0, 8)));
    }

    function addSavedGroup(group) {
        const list = loadSavedGroups().filter(g => g.id !== group.id);
        list.unshift({ id: group.id, name: group.name, faculty: group.faculty || "" });
        saveGroups(list);
        setActiveGroupId(group.id);
        return list;
    }

    function removeSavedGroup(groupId) {
        let list = loadSavedGroups().filter(g => g.id !== groupId);
        if (list.length === 0) {
            list = [DEFAULT_GROUP];
        }
        saveGroups(list);
        if (getActiveGroupId() === groupId) {
            setActiveGroupId(list[0].id);
        }
        return list;
    }

    function getActiveGroupId() {
        const v = Number(localStorage.getItem(ACTIVE_KEY));
        return Number.isFinite(v) && v > 0 ? v : loadSavedGroups()[0].id;
    }

    function setActiveGroupId(id) {
        localStorage.setItem(ACTIVE_KEY, String(id));
    }

    async function searchGroups(query, signal) {
        const url = "/api/groups/search?q=" + encodeURIComponent(query);
        const res = await fetch(url, { signal });
        if (!res.ok) {
            const err = await res.json().catch(() => ({}));
            throw new Error(err.error || ("HTTP " + res.status));
        }
        return res.json();
    }

    async function fetchDaySchedule(groupId, dateIso, signal) {
        const url = `/api/groups/${encodeURIComponent(groupId)}/day?date=${encodeURIComponent(dateIso)}`;
        const res = await fetch(url, { signal });
        if (!res.ok) {
            const err = await res.json().catch(() => ({}));
            const e = new Error(err.error || ("HTTP " + res.status));
            e.status = res.status;
            throw e;
        }
        return res.json();
    }

    return {
        resolveCampusId,
        loadSavedGroups,
        addSavedGroup,
        removeSavedGroup,
        getActiveGroupId,
        setActiveGroupId,
        searchGroups,
        fetchDaySchedule
    };
})();

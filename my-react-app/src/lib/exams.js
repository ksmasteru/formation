// The exams' small helpers (docs/DESIGN.md §3, §4.3): letters, labels, percentages, autosave, files.
import { useCallback, useEffect, useRef, useState } from "react";
import { apiClient } from "../apiClient";

export const letter = (i) => String.fromCharCode(65 + i);

// "AC" with the toggled letter added or removed, sorted like the backend
export const toggleLetter = (letters = "", l) =>
    (letters.includes(l) ? letters.replace(l, "") : letters + l).split("").sort().join("");

export const STATUS_LABEL = {
    EXTRACTING: "Lecture en cours",
    DRAFT: "Brouillon",
    EXTRACTION_FAILED: "Lecture échouée",
    PUBLISHED: "Publié",
};

export const STATUS_TONE = { EXTRACTING: "neutral", DRAFT: "warn", EXTRACTION_FAILED: "crit", PUBLISHED: "ok" };

// 0.62 -> "62 %"
export const rate = (r) => (r == null ? "—" : `${Math.round(r * 100)} %`);
export const percent = (score, total) => (total ? Math.round((100 * score) / total) : null);
// "14/20", or "—" when every question was cancelled
export const scoreText = (score, total) => (score == null ? "" : total ? `${score}/${total}` : "—");

export const dateTime = (iso) =>
    iso ? new Date(iso).toLocaleString("fr-FR", { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" }) : "—";
export const date = (iso) =>
    iso ? new Date(iso).toLocaleDateString("fr-FR", { day: "numeric", month: "short", year: "numeric" }) : "—";

// a file the API serves behind the bearer token, as a blob URL (revoke it when done)
export async function blobUrl(path) {
    const res = await apiClient.get(path, { responseType: "blob" });
    return URL.createObjectURL(res.data);
}

export async function download(path, fallbackName) {
    const res = await apiClient.get(path, { responseType: "blob" });
    const disposition = res.headers["content-disposition"] ?? "";
    const match = /filename\*=UTF-8''([^;]+)/i.exec(disposition);
    const name = match ? decodeURIComponent(match[1]) : fallbackName;
    const url = URL.createObjectURL(res.data);
    const a = Object.assign(document.createElement("a"), { href: url, download: name });
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
}

// Autosave of a whole answer map (EXAM_PLAN.md 1c): debounced, one save in flight at a time, the
// latest map sent after it, so an older save never lands after a newer one.
// state: "idle" | "saving" | "saved" | "error"
export function useAutosave(save, delay = 700) {
    const [state, setState] = useState("idle");
    const latest = useRef(null);
    const timer = useRef(null);
    const inFlight = useRef(false);
    const pending = useRef(false);

    const flush = useCallback(async () => {
        if (inFlight.current) {
            pending.current = true;
            return;
        }
        inFlight.current = true;
        setState("saving");
        try {
            do {
                pending.current = false;
                await save(latest.current);
            } while (pending.current);
            setState("saved");
        } catch {
            setState("error");
        } finally {
            inFlight.current = false;
        }
    }, [save]);

    const schedule = useCallback((answers) => {
        latest.current = answers;
        clearTimeout(timer.current);
        timer.current = setTimeout(flush, delay);
    }, [flush, delay]);

    // before "Me corriger": the last answers saved first
    const saveNow = useCallback(async () => {
        clearTimeout(timer.current);
        if (latest.current != null) await flush();
        while (inFlight.current) await new Promise((r) => setTimeout(r, 50));
    }, [flush]);

    useEffect(() => () => clearTimeout(timer.current), []);
    return { state, schedule, saveNow };
}

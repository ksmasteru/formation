// The exams' small helpers (docs/DESIGN.md §3, §4.3): letters, labels, percentages, autosave, files.
import { useCallback, useEffect, useRef, useState } from "react";
import { apiClient } from "../apiClient";

export const letter = (i) => String.fromCharCode(65 + i);

// "AC" with the toggled letter added or removed, sorted like the backend
export const toggleLetter = (letters = "", l) =>
    (letters.includes(l) ? letters.replace(l, "") : letters + l).split("").sort().join("");

export const STATUS_LABEL = {
    COLLECTING: "Photos en cours d'envoi",
    EXTRACTING: "Lecture en cours",
    DRAFT: "Brouillon",
    EXTRACTION_FAILED: "Lecture échouée",
    PUBLISHED: "Publié",
};

export const STATUS_TONE = { COLLECTING: "warn", EXTRACTING: "neutral", DRAFT: "warn", EXTRACTION_FAILED: "crit", PUBLISHED: "ok" };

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

// A photo of a test page made lighter before it is sent (D-70): at most 2000 px on its long side, as
// JPEG. A phone photo of 4–12 MB becomes a few hundred KB, which the AI reads as well. A file the
// browser can't draw (an iPhone's HEIC outside Safari) is sent as it is: the server says what to do.
export async function shrinkPhoto(file, max = 2000) {
    try {
        const bitmap = await createImageBitmap(file, { imageOrientation: "from-image" });
        const scale = Math.min(1, max / Math.max(bitmap.width, bitmap.height));
        const canvas = document.createElement("canvas");
        canvas.width = Math.round(bitmap.width * scale);
        canvas.height = Math.round(bitmap.height * scale);
        canvas.getContext("2d").drawImage(bitmap, 0, 0, canvas.width, canvas.height);
        bitmap.close();
        const blob = await new Promise((resolve) => canvas.toBlob(resolve, "image/jpeg", 0.85));
        return blob ?? file;
    } catch {
        return file;
    }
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

// ---- when the results go out (D-64) ----

// an ISO time as a datetime-local input's value, in the viewer's time zone ("2026-12-12T18:00")
export function localInput(iso) {
    const d = new Date(iso);
    const pad = (n) => String(n).padStart(2, "0");
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

// the default date offered: tomorrow at 18:00
export function tomorrowAt18() {
    const d = new Date();
    d.setDate(d.getDate() + 1);
    d.setHours(18, 0, 0, 0);
    return localInput(d.toISOString());
}

// a choice { mode: "now" | "at", at: datetime-local value }: complete, and a date to come
export const resultsValid = (choice) =>
    choice.mode === "now" || (choice.mode === "at" && Boolean(choice.at) && new Date(choice.at).getTime() > Date.now());

// the request body: { now: true } or { at: ISO }
export const resultsBody = (choice) => (choice.mode === "now" ? { now: true } : { at: new Date(choice.at).toISOString() });

// Formatting and small helpers shared by the pages (French locale).

// Date -> "YYYY-MM-DD" in the browser's timezone (toISOString() would use UTC and could shift the day)
export const localIso = (d) =>
    `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;

// "2026-10-25" -> "25 oct. 2026", read as a local date for the same reason
export const formatDay = (iso) => {
    if (!iso) return "—";
    const [y, m, d] = iso.split("-").map(Number);
    return new Date(y, m - 1, d).toLocaleDateString("fr-FR", { year: "numeric", month: "short", day: "numeric" });
};

// the backend's error message (ErrorFormat.message), else the page's own words
export const serverMessage = (err, fallback) => err.response?.data?.message || fallback;

// French plural: 0 and 1 take the singular. plural(3, "étudiant") -> "étudiants"
export const plural = (n, singular, pluralForm = `${singular}s`) => (n > 1 ? pluralForm : singular);

// what a search compares: no case, accents, dashes, spaces nor punctuation. « Bloc-2 » and « bloc 2 » are the same
export const squash = (text) => (text ?? "").normalize("NFD").toLowerCase().replace(/[^\p{L}\p{N}@]/gu, "");

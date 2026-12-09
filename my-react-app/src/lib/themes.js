// The branches and themes of a formation's courses and tests (DESIGN.md D-62): the two branches, and
// the formation's themes (GET /api/v1/themes: [{ id, branch, name, courses, exams }]) for the suggestions.
import { useCallback, useEffect, useState } from "react";
import { apiClient } from "../apiClient";

export const BRANCHES = ["COMMUN", "SPECIALITE"];
export const BRANCH_LABEL = { COMMUN: "Commun", SPECIALITE: "Spécialité" };

// reload() after a new theme was created
export function useThemes() {
    const [themes, setThemes] = useState([]);
    const reload = useCallback(() => apiClient.get("/api/v1/themes").then((r) => setThemes(r.data)).catch(() => {}), []);
    useEffect(() => { reload(); }, [reload]);
    return { themes, reload };
}

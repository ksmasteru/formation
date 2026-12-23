// When a test's results go out (DESIGN.md D-64): "à une date et une heure" (the copies sent are graded
// then, and every student told) or "dès maintenant" (each copy graded when it is sent). A choice is
// { mode: "now" | "at" | null, at: datetime-local value }; lib/exams.js turns it into the request.
import { useId, useState } from "react";
import { localInput } from "../lib/exams";
import { cn } from "@/lib/utils";

export function ResultsChoice({ value, onChange, disabled }) {
    const name = useId();
    // the earliest date offered, set when the choice opens
    const [min] = useState(() => localInput(new Date(Date.now() + 5 * 60_000).toISOString()));
    const option = (mode, title, hint, extra) => (
        <label className={cn("flex items-start gap-3 rounded-md border px-3 py-2.5", value.mode === mode ? "border-primary bg-primary/[0.06]" : "hover:bg-accent")}>
            <input type="radio" name={name} className="mt-0.5 size-4 accent-primary" checked={value.mode === mode} disabled={disabled}
                onChange={() => onChange({ ...value, mode })} />
            <span className="min-w-0 flex-1 text-sm">
                <span className="font-medium text-foreground">{title}</span>
                <span className="mt-0.5 block text-xs text-muted-foreground">{hint}</span>
                {value.mode === mode && extra}
            </span>
        </label>
    );
    return (
        <fieldset className="space-y-2">
            <legend className="mb-2 text-sm font-medium text-foreground">Quand les étudiants verront-ils leurs résultats ?</legend>
            {option("at", "À une date et une heure",
                "Conseillé pour un concours blanc : les copies envoyées d'ici là sont corrigées à ce moment-là, et chaque étudiant est prévenu.",
                <input type="datetime-local" required min={min} value={value.at} disabled={disabled}
                    onChange={(e) => onChange({ ...value, at: e.target.value })} aria-label="Date et heure des résultats"
                    className="relative z-[1] mt-2 h-9 rounded-md border bg-background px-3 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring" />)}
            {option("now", "Dès maintenant",
                "Chaque copie est corrigée dès son envoi : l'étudiant voit aussitôt sa note et les bonnes réponses.")}
        </fieldset>
    );
}

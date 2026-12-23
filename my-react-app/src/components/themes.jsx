// The branches and themes' parts (DESIGN.md D-62): two branches, Commun and Spécialité, each with its
// themes. A theme is typed once, then suggested (lib/themes.js); a new name creates it in its branch.
import { useId, useState } from "react";
import { Plus, X } from "lucide-react";
import { Button } from "@/components/ui/button";
import { BRANCHES, BRANCH_LABEL } from "../lib/themes";
import { cn } from "@/lib/utils";

// "Commun · Législation", one chip per theme; onRemove adds a cross
export function ThemeChips({ themes, onRemove, className }) {
    if (!themes?.length) return null;
    return (
        <ul className={cn("flex flex-wrap gap-1.5", className)}>
            {themes.map((t) => (
                <li key={t.id ?? `${t.branch}-${t.name}`}
                    className={cn("inline-flex items-center gap-1 rounded-xl px-2 py-0.5 text-xs font-medium",
                        t.branch === "COMMUN" ? "bg-primary/10 text-primary-ink" : "bg-ok/10 text-ok")}>
                    <span><span className="font-normal">{BRANCH_LABEL[t.branch]} ·</span> {t.name}</span>
                    {onRemove && (
                        <button type="button" onClick={() => onRemove(t)} aria-label={`Retirer ${t.name}`} className="rounded-full hover:bg-foreground/10">
                            <X className="size-3" />
                        </button>
                    )}
                </li>
            ))}
        </ul>
    );
}

// the branch (two buttons) and the theme (typed, with that branch's themes suggested)
export function BranchThemeFields({ branch, onBranch, theme, onTheme, themes, disabled }) {
    const listId = useId();
    const suggestions = themes.filter((t) => t.branch === branch);
    return (
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-[auto_1fr] sm:items-end">
            <div>
                <span className="block text-sm text-muted-foreground">Branche</span>
                <div className="mt-1 inline-flex rounded-md border p-0.5 text-sm" role="group" aria-label="Branche">
                    {BRANCHES.map((b) => (
                        <button key={b} type="button" aria-pressed={branch === b} disabled={disabled} onClick={() => onBranch(b)}
                            className={cn("rounded px-3 py-1.5 outline-none focus-visible:ring-2 focus-visible:ring-ring",
                                branch === b ? "bg-primary text-primary-foreground" : "text-muted-foreground hover:text-foreground")}>
                            {BRANCH_LABEL[b]}
                        </button>
                    ))}
                </div>
            </div>
            <label className="text-sm">
                <span className="text-muted-foreground">Thème {suggestions.length > 0 ? "(choisissez-en un ou tapez-en un nouveau)" : "(tapez-en un : il sera proposé ensuite)"}</span>
                <input list={listId} value={theme} onChange={(e) => onTheme(e.target.value)} maxLength={80} disabled={disabled}
                    placeholder={branch === "COMMUN" ? "Législation" : "Pharmacologie"}
                    className="mt-1 h-9 w-full rounded-md border bg-background px-3 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring" />
                <datalist id={listId}>{suggestions.map((t) => <option key={t.id} value={t.name} />)}</datalist>
            </label>
        </div>
    );
}

// a test's themes, any mix of the two branches: the chips, a cross to remove one, a line to add one
export function ThemeTagger({ value, onChange, themes, disabled }) {
    const [branch, setBranch] = useState("COMMUN");
    const [name, setName] = useState("");
    const add = () => {
        const clean = name.trim().replace(/\s+/g, " ");
        if (!clean) return;
        const known = themes.find((t) => t.branch === branch && t.name.toLowerCase() === clean.toLowerCase());
        const next = known ? { id: known.id, branch, name: known.name } : { branch, name: clean.charAt(0).toUpperCase() + clean.slice(1) };
        if (!value.some((t) => t.branch === next.branch && t.name.toLowerCase() === next.name.toLowerCase())) onChange([...value, next]);
        setName("");
    };
    return (
        <div className="space-y-3">
            {value.length > 0 ? <ThemeChips themes={value} onRemove={disabled ? null : (t) => onChange(value.filter((x) => x !== t))} />
                : <p className="text-sm text-muted-foreground">Aucun thème pour l'instant.</p>}
            {!disabled && (
                <form onSubmit={(e) => { e.preventDefault(); add(); }} className="flex flex-wrap items-end gap-2">
                    <div className="min-w-0 flex-1">
                        <BranchThemeFields branch={branch} onBranch={setBranch} theme={name} onTheme={setName} themes={themes} />
                    </div>
                    <Button type="submit" variant="outline" size="sm" className="h-9" disabled={!name.trim()}><Plus aria-hidden="true" />Ajouter</Button>
                </form>
            )}
        </div>
    );
}

// A list's filters, in one frame above it (the model's, DESIGN D-76): the search on its own line, a row of choices for each
// question, the selects; then the count of what they leave.
import { useId } from "react";
import { Search } from "lucide-react";
import { cn } from "@/lib/utils";

export const FilterFrame = ({ children }) => <div className="space-y-3 rounded-md border border-border bg-card p-3">{children}</div>;

export const FilterRow = ({ children }) => <div className="flex flex-wrap items-center gap-x-6 gap-y-3">{children}</div>;

export const SearchField = ({ value, onChange, label, placeholder, className }) => (
    <label className={cn("relative block w-full max-w-xl", className)}>
        <span className="sr-only">{label}</span>
        <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted-foreground" aria-hidden="true" />
        <input type="search" value={value} onChange={(e) => onChange(e.target.value)} placeholder={placeholder} enterKeyHint="search"
            className="h-10 w-full rounded-md border border-input bg-background pl-9 pr-3 text-sm outline-none placeholder:text-muted-foreground focus-visible:border-ring focus-visible:ring-2 focus-visible:ring-ring/30" />
    </label>
);

// one question, its answers side by side: options [[value, label]]
export function Choices({ label, options, value, onChange }) {
    const id = useId();
    return (
        <div role="group" aria-labelledby={id} className="flex flex-wrap items-center gap-x-1.5 gap-y-2.5">
            <span id={id} className="mr-1 font-data text-[11px] font-medium uppercase tracking-[0.1em] text-muted-foreground">{label}</span>
            {options.map(([key, text]) => (
                <button key={key} type="button" aria-pressed={value === key} onClick={() => onChange(key)}
                    className={cn("h-8 rounded-full border px-3 text-sm outline-none transition-colors focus-visible:ring-2 focus-visible:ring-ring",
                        value === key ? "border-primary bg-primary font-medium text-primary-foreground" : "border-input text-foreground hover:bg-accent")}>
                    {text}
                </button>
            ))}
        </div>
    );
}

export const FilterSelect = ({ label, value, onChange, children }) => (
    <select value={value} onChange={(e) => onChange(e.target.value)} aria-label={label}
        className="h-9 max-w-full rounded-md border border-input bg-background px-3 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring">
        {children}
    </select>
);

export const Count = ({ children }) => <p role="status" className="text-sm text-muted-foreground">{children}</p>;

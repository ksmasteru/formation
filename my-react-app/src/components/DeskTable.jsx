// A list as a table, for a computer (ui-practices P12, DESIGN D-76): one line per row, the columns aligned to compare, and
// the whole line opens the row's page. On a phone the pages keep their cards (useMinWidth.js).
//
//   columns: [{ key, label, width (a grid track: "minmax(0,2fr)", "7rem"), cell(row), end }]; the first one's text is the
//            link; end: a number, aligned to the right
//   to(row): the page it opens, null when there is none; state: the navigation state passed with it
//   what a cell holds to press (a button, a link) takes "relative z-[1]", above the line's own link
import { Link } from "react-router-dom";
import { ChevronRight } from "lucide-react";
import { cn } from "@/lib/utils";

export default function DeskTable({ label, columns, rows, keyOf, to = () => null, state, empty, className }) {
    const opens = rows.some((row) => to(row));
    const grid = { gridTemplateColumns: [...columns.map((c) => c.width), opens && "1rem"].filter(Boolean).join(" ") };
    return (
        <div role="table" aria-label={label} className={cn("overflow-clip rounded-md border border-border bg-card text-sm", className)}>
            <div role="row" style={grid} className="sticky top-16 z-[5] grid items-center gap-x-4 border-b border-border bg-muted px-4 py-2.5">
                {columns.map((c) => (
                    <span key={c.key} role="columnheader" className={cn("truncate font-data text-[10px] font-medium uppercase tracking-[0.12em] text-muted-foreground", c.end && "text-right")}>{c.label}</span>
                ))}
                {opens && <span role="columnheader"><span className="sr-only">Ouvrir</span></span>}
            </div>
            {rows.map((row) => {
                const page = to(row);
                return (
                    <div key={keyOf(row)} role="row" style={grid}
                        className={cn("relative grid items-center gap-x-4 border-b border-border px-4 py-3 last:border-b-0", page && "transition-colors hover:bg-accent/50 has-[a:focus-visible]:bg-accent/60")}>
                        {columns.map((c, i) => (
                            <div key={c.key} role="cell" className={cn("min-w-0", c.end && "text-right")}>
                                {i === 0 && page
                                    ? <Link to={page} state={state?.(row)} className="block outline-none after:absolute after:inset-0">{c.cell(row)}</Link>
                                    : c.cell(row)}
                            </div>
                        ))}
                        {opens && <span role="cell" aria-hidden="true">{page && <ChevronRight className="size-4 text-muted-foreground" />}</span>}
                    </div>
                );
            })}
            {rows.length === 0 && empty && <p className="px-4 py-6 text-center text-muted-foreground">{empty}</p>}
        </div>
    );
}

// a cell of two lines: what it says, and what goes with it. strong: the row's title, which wraps rather than lose its end
export const TwoLines = ({ main, sub, strong = false }) => (
    <>
        <span className={cn("text-foreground", strong ? "line-clamp-2 font-medium" : "block truncate")} title={typeof main === "string" ? main : undefined}>{main || "—"}</span>
        {sub && <span className="block truncate text-xs text-muted-foreground" title={typeof sub === "string" ? sub : undefined}>{sub}</span>}
    </>
);

// a figure: « — » keeps its place when there is none
export const Figure = ({ children }) => <span className="font-data font-semibold text-foreground">{children ?? "—"}</span>;

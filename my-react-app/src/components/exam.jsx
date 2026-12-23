// The exams' shared parts (docs/DESIGN.md §4.3): the question card (answering, key entry, report),
// score and status badges, the report, the PDF viewer (react-pdf: Android Chrome shows no PDF in an
// iframe) and the one-hue bar used by the progress page and the dashboard.
import { useEffect, useRef, useState } from "react";
import { Document, Page } from "react-pdf";
import { Ban, Check, CircleAlert, FileText, LoaderCircle, Minus, X } from "lucide-react";
import { cn } from "@/lib/utils";
import { Button } from "@/components/ui/button";
import { Sheet, SheetContent, SheetDescription, SheetHeader, SheetTitle } from "@/components/ui/sheet";
import { Tooltip, TooltipContent, TooltipProvider, TooltipTrigger } from "@/components/ui/tooltip";
import { blobUrl, letter, percent, scoreText, toggleLetter } from "@/lib/exams";

// ---- a question ----

// mode "answer": checkboxes; "key": ticking the correct options; "report": given vs correct, read-only.
// action: a control at the top right of the card (practice: "Corriger cette question", D-69)
export function QuestionCard({ question, value = "", onChange, disabled, mode = "answer", correct, outcome, cancelled, id, action }) {
    const report = mode === "report";
    return (
        <article id={id} className={cn("scroll-mt-32 rounded-lg border bg-card p-4", outcomeBorder(outcome), cancelled && "opacity-70")}>
            <header className="flex items-start justify-between gap-3">
                <p className="font-data text-xs text-subtle">
                    Question {question.no}
                    {question.sourceNo != null && question.sourceNo !== question.no && <span> · n° {question.sourceNo} du sujet</span>}
                    {question.topic && <span> · {question.topic}</span>}
                </p>
                <span className="flex shrink-0 items-center gap-2">
                    {report && <OutcomeBadge outcome={outcome} />}
                    {mode === "key" && cancelled && <span className="text-xs font-medium text-warn">Annulée</span>}
                    {action}
                </span>
            </header>
            {question.context && (
                <p className="mt-2 whitespace-pre-line rounded-md bg-foreground/[0.04] px-3 py-2 text-sm text-muted-foreground">{question.context}</p>
            )}
            <p className="mt-2 whitespace-pre-line text-[15px] font-medium leading-snug text-foreground">{question.stem}</p>
            <ul className="mt-3 space-y-1.5">
                {question.options.map((text, i) => {
                    const l = letter(i);
                    const ticked = value.includes(l);
                    const isCorrect = correct?.includes(l);
                    return (
                        <li key={l}>
                            <label className={cn(
                                "flex min-h-11 items-start gap-3 rounded-md border px-3 py-2.5 text-sm transition-colors",
                                !report && !disabled && "cursor-pointer hover:bg-accent",
                                !report && ticked && "border-primary bg-primary/[0.07]",
                                report && isCorrect && "border-ok/50 bg-ok/10",
                                report && ticked && !isCorrect && "border-crit/50 bg-crit/10",
                            )}>
                                <input type="checkbox" className="mt-0.5 size-4 shrink-0 accent-primary"
                                    checked={ticked} disabled={disabled || report}
                                    onChange={() => onChange?.(toggleLetter(value, l))} />
                                <span className="font-data text-xs font-semibold text-subtle">{l}</span>
                                <span className="flex-1 text-foreground">{text}</span>
                                {report && isCorrect && <span className="flex items-center gap-1 text-xs font-medium text-ok"><Check className="size-3.5" aria-hidden="true" />Bonne réponse</span>}
                                {report && ticked && !isCorrect && <span className="flex items-center gap-1 text-xs font-medium text-crit"><X className="size-3.5" aria-hidden="true" />Votre choix</span>}
                            </label>
                        </li>
                    );
                })}
            </ul>
        </article>
    );
}

const outcomeBorder = (o) => ({ RIGHT: "border-ok/40", WRONG: "border-crit/40", BLANK: "border-warn/40" }[o] ?? "border-border");

const OUTCOMES = {
    RIGHT: { label: "Juste", icon: Check, cls: "bg-ok/10 text-ok" },
    WRONG: { label: "Fausse", icon: X, cls: "bg-crit/10 text-crit" },
    BLANK: { label: "Sans réponse", icon: Minus, cls: "bg-warn/10 text-warn" },
    CANCELLED: { label: "Annulée", icon: Ban, cls: "bg-foreground/[0.06] text-muted-foreground" },
};

export function OutcomeBadge({ outcome }) {
    const o = OUTCOMES[outcome];
    if (!o) return null;
    const Icon = o.icon;
    return (
        <span className={cn("inline-flex shrink-0 items-center gap-1 rounded-full px-2 py-0.5 text-xs font-medium", o.cls)}>
            <Icon className="size-3.5" aria-hidden="true" />{o.label}
        </span>
    );
}

// "14/20 · 70 %"
export function Score({ score, total, className }) {
    if (score == null) return null;
    const p = percent(score, total);
    return (
        <span className={cn("font-data text-sm font-semibold text-foreground", className)}>
            {scoreText(score, total)}{p != null && <span className="font-normal text-muted-foreground"> · {p} %</span>}
        </span>
    );
}

export function Pill({ tone = "neutral", children }) {
    const cls = {
        neutral: "bg-foreground/[0.06] text-muted-foreground",
        primary: "bg-primary/10 text-primary-ink",
        ok: "bg-ok/10 text-ok",
        warn: "bg-warn/10 text-warn",
        crit: "bg-crit/10 text-crit",
    }[tone];
    return <span className={cn("inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-xs font-medium", cls)}>{children}</span>;
}

// ---- the report (rule 4, D-43) ----

export function ReportView({ report, actions }) {
    const [onlyMistakes, setOnlyMistakes] = useState(false);
    const a = report.attempt;
    const rows = onlyMistakes ? report.rows.filter((r) => r.outcome === "WRONG" || r.outcome === "BLANK") : report.rows;
    const p = percent(a.score, a.total);
    return (
        // on a computer the score and its actions stay beside the questions (DESIGN D-76)
        <div className="space-y-5 xl:grid xl:grid-cols-[minmax(0,56rem)_22rem] xl:items-start xl:gap-8 xl:space-y-0">
            <section className="rounded-lg border bg-card p-5 xl:sticky xl:top-20 xl:order-2">
                <p className="text-sm text-muted-foreground">{report.studentName ?? "Votre note"}</p>
                <p className="mt-1 font-data text-4xl font-semibold tracking-tight text-foreground">
                    {a.total ? `${a.score}/${a.total}` : "—"}
                    {p != null && <span className="ml-2 text-xl font-normal text-muted-foreground">{p} %</span>}
                </p>
                {a.total === 0 && <p className="mt-1 text-sm text-muted-foreground">Toutes les questions ont été annulées.</p>}
                <ul className="mt-4 flex flex-wrap gap-2">
                    <li><OutcomeBadge outcome="RIGHT" /> <span className="font-data text-sm">{report.right}</span></li>
                    <li><OutcomeBadge outcome="WRONG" /> <span className="font-data text-sm">{report.wrong}</span></li>
                    <li><OutcomeBadge outcome="BLANK" /> <span className="font-data text-sm">{report.blank}</span></li>
                    {report.cancelled > 0 && <li><OutcomeBadge outcome="CANCELLED" /> <span className="font-data text-sm">{report.cancelled}</span></li>}
                </ul>
                {actions && <div className="mt-4 flex flex-wrap gap-2">{actions}</div>}
            </section>
            <div className="min-w-0 space-y-5">
            <div className="flex items-center justify-between gap-3">
                <h2 className="text-sm font-semibold text-foreground">{onlyMistakes ? "Erreurs" : "Toutes les questions"} <span className="font-normal text-muted-foreground">{rows.length}</span></h2>
                <div className="inline-flex rounded-md border p-0.5 text-sm" role="group" aria-label="Filtre">
                    {[[false, "Tout"], [true, "Mes erreurs"]].map(([v, label]) => (
                        <button key={label} type="button" aria-pressed={onlyMistakes === v} onClick={() => setOnlyMistakes(v)}
                            className={cn("rounded px-3 py-1 outline-none focus-visible:ring-2 focus-visible:ring-ring",
                                onlyMistakes === v ? "bg-primary text-primary-foreground" : "text-muted-foreground hover:text-foreground")}>
                            {label}
                        </button>
                    ))}
                </div>
            </div>
            {rows.length === 0 && <p className="text-sm text-muted-foreground">Aucune erreur : bravo !</p>}
            {rows.map((r) => (
                <QuestionCard key={r.no} mode="report" question={r} value={r.given ?? ""} correct={r.correct ?? ""}
                    outcome={r.outcome} cancelled={r.outcome === "CANCELLED"} />
            ))}
            </div>
        </div>
    );
}

// ---- PDFs ----

// a PDF of the API in a side sheet, every page fit to the width
export function PdfSheet({ open, onOpenChange, path, title, description }) {
    return (
        <Sheet open={open} onOpenChange={onOpenChange}>
            <SheetContent side="right" className="w-full max-w-none gap-0 p-0 sm:max-w-2xl">
                <SheetHeader className="border-b">
                    <SheetTitle>{title}</SheetTitle>
                    {description && <SheetDescription>{description}</SheetDescription>}
                </SheetHeader>
                <div className="flex-1 overflow-y-auto bg-foreground/[0.03] p-3">{open && <PdfPages path={path} />}</div>
            </SheetContent>
        </Sheet>
    );
}

export function PdfPages({ path }) {
    // the loaded file, for its path: a new path shows "loading" until its own file is there
    const [file, setFile] = useState({ path: null, url: null, error: false });
    const url = file.path === path ? file.url : null;
    const error = file.path === path && file.error;
    const [pages, setPages] = useState(0);
    const [width, setWidth] = useState(0);
    const box = useRef(null);

    useEffect(() => {
        let revoked = false;
        let current = null;
        blobUrl(path).then((u) => {
            current = u;
            if (revoked) URL.revokeObjectURL(u);
            else setFile({ path, url: u, error: false });
        }).catch(() => { if (!revoked) setFile({ path, url: null, error: true }); });
        return () => {
            revoked = true;
            if (current) URL.revokeObjectURL(current);
        };
    }, [path]);

    useEffect(() => {
        const el = box.current;
        if (!el) return undefined;
        const ro = new ResizeObserver(([entry]) => setWidth(Math.floor(entry.contentRect.width)));
        ro.observe(el);
        return () => ro.disconnect();
    }, []);

    return (
        <div ref={box} className="w-full">
            {error && <p className="flex items-center gap-2 p-4 text-sm text-crit"><CircleAlert className="size-4" aria-hidden="true" />Le PDF n'a pas pu être ouvert.</p>}
            {!url && !error && <p className="flex items-center gap-2 p-4 text-sm text-muted-foreground"><LoaderCircle className="size-4 animate-spin" aria-hidden="true" />Chargement du PDF…</p>}
            {url && width > 0 && (
                <Document file={url} onLoadSuccess={({ numPages }) => setPages(numPages)} onLoadError={() => setFile({ path, url: null, error: true })} loading={null}>
                    {Array.from({ length: pages }, (_, i) => (
                        <Page key={i} pageNumber={i + 1} width={width} className="mb-3 overflow-hidden rounded border bg-white shadow-xs"
                            renderAnnotationLayer={false} renderTextLayer={false} />
                    ))}
                </Document>
            )}
        </div>
    );
}

export function PdfButton({ path, title, label = "Voir le sujet original", variant = "outline", description }) {
    const [open, setOpen] = useState(false);
    return (
        <>
            <Button variant={variant} size="sm" onClick={() => setOpen(true)}><FileText aria-hidden="true" />{label}</Button>
            <PdfSheet open={open} onOpenChange={setOpen} path={path} title={title} description={description} />
        </>
    );
}

// ---- one-hue bars (dataviz: single series, value in text ink, tooltip on hover) ----

// rows: [{ key, label, sub?, value (0..1), detail, href? }]. The value is also written next to the bar
export function RateBars({ rows, valueLabel, renderLabel }) {
    return (
        <TooltipProvider delayDuration={150}>
            <ul className="space-y-3">
                {rows.map((r) => (
                    <li key={r.key}>
                        <Tooltip>
                            <TooltipTrigger asChild>
                                <div className="group rounded-md outline-none focus-visible:ring-2 focus-visible:ring-ring" tabIndex={0}>
                                    <div className="flex items-baseline justify-between gap-3 text-sm">
                                        <span className="min-w-0 flex-1 text-foreground">{renderLabel ? renderLabel(r) : r.label}</span>
                                        <span className="shrink-0 font-data text-sm font-semibold text-foreground">{valueLabel(r)}</span>
                                    </div>
                                    {r.sub && <p className="mt-0.5 truncate text-xs text-muted-foreground">{r.sub}</p>}
                                    <div className="mt-1.5 h-2 w-full overflow-hidden rounded-full bg-foreground/[0.07]">
                                        <div className="h-full rounded-full bg-primary transition-[width] group-hover:bg-primary/80"
                                            style={{ width: `${Math.max(0, Math.min(1, r.value ?? 0)) * 100}%` }} />
                                    </div>
                                </div>
                            </TooltipTrigger>
                            {r.detail && <TooltipContent side="top" className="max-w-xs">{r.detail}</TooltipContent>}
                        </Tooltip>
                    </li>
                ))}
            </ul>
        </TooltipProvider>
    );
}

// a small trend of scores (0..100), one thin column each, the last one labelled
export function ScoreTrend({ scores, label }) {
    if (!scores.length) return null;
    return (
        <TooltipProvider delayDuration={100}>
            <div className="flex h-12 items-end gap-[2px]" role="img" aria-label={label}>
                {scores.map((s, i) => (
                    <Tooltip key={s.key ?? i}>
                        <TooltipTrigger asChild>
                            <div className="flex h-full w-3 shrink-0 items-end" tabIndex={-1}>
                                <div className="w-full rounded-t-[4px] bg-primary/80 hover:bg-primary" style={{ height: `${Math.max(4, s.value)}%` }} />
                            </div>
                        </TooltipTrigger>
                        <TooltipContent side="top">{s.detail}</TooltipContent>
                    </Tooltip>
                ))}
            </div>
        </TooltipProvider>
    );
}

export function StatTile({ label, value, hint }) {
    return (
        <div className="rounded-lg border bg-card px-4 py-3">
            <p className="text-xs text-muted-foreground">{label}</p>
            <p className="mt-1 font-data text-2xl font-semibold tracking-tight text-foreground">{value}</p>
            {hint && <p className="mt-0.5 text-xs text-muted-foreground">{hint}</p>}
        </div>
    );
}

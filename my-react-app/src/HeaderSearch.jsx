// The search of every page (ui-practices P14, DESIGN D-76): the formation's tests, students (staff only), courses and
// documents, found by name without leaving the page. The first ones open under the box; « Voir les N » shows the rest.
// ↑ ↓ then Enter opens a line, Esc closes. Case, accents, dashes and spaces don't count.
// The lists are the ones the person's own pages read (the server keeps each to their formation), loaded when the box
// opens and kept only while the page is; nothing is searched on the server.
// Under 768 px there is no room for the box: SearchShortcut, a magnifier that opens it at the top of the screen.
import { useEffect, useId, useMemo, useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import { LoaderCircle, Search, X } from "lucide-react";
import { cn } from "@/lib/utils";
import { Sheet, SheetContent, SheetTitle } from "@/components/ui/sheet";
import { apiClient } from "./apiClient";
import { useAuth } from "./AuthContext";
import { STATUS_LABEL } from "./lib/exams";
import { BRANCH_LABEL } from "./lib/themes";
import { plural, squash } from "./lib/format";
import { NAV_LINKS } from "./roleTabs";

const SHOWN = 7;
const focusRing = "outline-none focus-visible:ring-2 focus-visible:ring-ring";

const examLine = (e, student) => (student
  ? { to: e.mySubmission?.status === "GRADED" ? `/examens/${e.id}/rapport` : `/examens/${e.id}`, sub: e.mySubmission?.status === "GRADED" ? "Examen corrigé" : "Examen" }
  : { to: e.status === "PUBLISHED" ? `/resultats/${e.id}` : `/tests/${e.id}`, sub: `Test · ${STATUS_LABEL[e.status] ?? "—"}` });

// everything that can be found, one line each: { key, icon, title, sub, to }
async function loadLines(role) {
  const student = role === "STUDENT";
  const get = (url) => apiClient.get(url).then((r) => r.data);
  const answers = await Promise.allSettled([
    get("/api/v1/exams"), student ? Promise.resolve([]) : get("/api/v1/students"), get("/api/v1/courses"), get("/api/v1/files"),
  ]);
  if (answers.every((a) => a.status === "rejected")) throw answers[0].reason;
  const [exams, students, courses, files] = answers.map((a) => (a.status === "fulfilled" ? a.value : []));
  return [
    ...exams.map((e) => ({ key: `e${e.id}`, icon: NAV_LINKS[student ? "exams" : "results"].icon, title: e.title, ...examLine(e, student) })),
    ...students.map((s) => ({ key: `s${s.studentId}`, icon: NAV_LINKS.students.icon, title: s.name, sub: `Étudiant · ${s.email}`, to: `/etudiants/${s.studentId}` })),
    ...courses.map((c) => ({ key: `c${c.id}`, icon: NAV_LINKS.courses.icon, title: c.title,
      sub: ["Cours", c.theme && BRANCH_LABEL[c.theme.branch], c.theme?.name].filter(Boolean).join(" · "), to: `/cours?${new URLSearchParams({ q: c.title })}` })),
    ...(files.files ?? []).map((f) => ({ key: `f${f.id}`, icon: NAV_LINKS.search.icon, title: f.name, sub: "Document", to: `/documents?${new URLSearchParams({ q: f.name })}` })),
  ].map((line) => ({ ...line, inTitle: squash(line.title), words: squash(`${line.title} ${line.sub}`) }));
}

// the lines holding every word typed, those whose name starts with them first
function find(lines, typed) {
  const words = typed.trim().split(/\s+/).map(squash).filter(Boolean);
  if (words.length === 0) return [];
  const all = words.join("");
  const rank = (l) => (l.inTitle.startsWith(all) ? 0 : l.inTitle.includes(all) ? 1 : 2);
  return lines.filter((l) => l.words.includes(all) || words.every((w) => l.words.includes(w))).sort((a, b) => rank(a) - rank(b));
}

// panel: the results fill the sheet of a phone instead of opening under the box
export default function HeaderSearch({ panel = false, onLeave }) {
  const { user } = useAuth();
  const navigate = useNavigate();
  const [typed, setTyped] = useState("");
  const [open, setOpen] = useState(false);
  const [lines, setLines] = useState(null); // null until loaded
  const [failed, setFailed] = useState(false);
  const [all, setAll] = useState(false);
  const [at, setAt] = useState(-1); // the line the arrows are on
  const box = useRef(null);
  const field = useRef(null);
  const listId = useId();
  const students = user?.role !== "STUDENT";

  const load = () => {
    setFailed(false);
    loadLines(user?.role).then(setLines).catch(() => setFailed(true));
  };
  const start = () => { setOpen(true); if (!lines) load(); };

  // a click outside closes it
  useEffect(() => {
    if (!open || panel) return undefined;
    const onDown = (e) => box.current && !box.current.contains(e.target) && setOpen(false);
    document.addEventListener("mousedown", onDown);
    return () => document.removeEventListener("mousedown", onDown);
  }, [open, panel]);

  const found = useMemo(() => (lines ? find(lines, typed) : []), [lines, typed]);
  const shown = all ? found : found.slice(0, SHOWN);
  const visible = open && typed.trim() !== "";

  const change = (text) => { setTyped(text); setAt(-1); setAll(false); start(); };
  const go = (line) => { setOpen(false); setTyped(""); setAt(-1); field.current?.blur(); onLeave?.(); navigate(line.to); };
  const onKeyDown = (e) => {
    if (e.key === "Escape" && !panel) setOpen(false);
    else if (e.key === "Tab" && !panel) setOpen(false);
    else if ((e.key === "ArrowDown" || e.key === "ArrowUp") && shown.length > 0) {
      e.preventDefault();
      setOpen(true);
      // past either end: back to the box
      setAt((i) => (e.key === "ArrowDown" ? (i + 2) % (shown.length + 1) - 1 : (i + shown.length + 1) % (shown.length + 1) - 1));
    }
  };

  const results = visible && (
    <div className={cn(panel ? "min-h-0 flex-1 overflow-y-auto" : "absolute inset-x-0 top-full z-50 mt-2 max-h-[calc(100dvh-6rem)] overflow-y-auto overscroll-contain rounded-lg border border-border bg-popover text-popover-foreground shadow-xl")}>
      <p role="status" className={cn("px-4 text-sm text-muted-foreground", found.length > 0 ? "sr-only" : "flex items-center gap-2 py-4")}>
        {failed ? <span className="text-crit">Recherche impossible : vérifiez la connexion.</span>
          : !lines ? <><LoaderCircle className="size-4 animate-spin" aria-hidden="true" />Recherche…</>
          : found.length === 0 ? "Rien ne correspond."
          : `${found.length} ${plural(found.length, "résultat")}`}
      </p>
      {failed && <button type="button" onClick={load} className={cn("mb-3 ml-4 rounded-sm text-sm font-medium text-primary underline", focusRing)}>Réessayer</button>}
      {found.length > 0 && (
        <ul id={listId} role="listbox" aria-label="Résultats" className="py-1">
          {shown.map((line, i) => (
            <li key={line.key} id={`${listId}-${i}`} role="option" aria-selected={at === i} onMouseMove={() => at !== i && setAt(i)} onClick={() => go(line)}
              className={cn("flex min-h-11 cursor-pointer items-center gap-3 px-4 py-2.5", at === i && "bg-accent")}>
              <line.icon className="size-5 shrink-0 text-muted-foreground" aria-hidden="true" />
              <span className="min-w-0 flex-1">
                <span className="block truncate text-sm font-medium text-foreground">{line.title}</span>
                <span className="block truncate text-xs text-muted-foreground">{line.sub}</span>
              </span>
            </li>
          ))}
        </ul>
      )}
      {found.length > shown.length && (
        <button type="button" onClick={() => setAll(true)}
          className="flex min-h-11 w-full items-center border-t border-border px-4 text-sm font-medium text-primary outline-none hover:bg-accent focus-visible:bg-accent">
          Voir les {found.length} résultats
        </button>
      )}
    </div>
  );

  return (
    <form ref={box} role="search" onSubmit={(e) => { e.preventDefault(); if (visible && shown.length > 0) go(shown[Math.max(0, at)]); }}
      className={cn("relative min-w-0 flex-1", panel && "flex min-h-0 flex-col")}>
      <div className="flex h-11 shrink-0 items-center rounded-full border border-input bg-card pl-3.5 pr-1 transition-colors focus-within:border-ring focus-within:ring-1 focus-within:ring-ring dark:border-transparent dark:bg-secondary dark:focus-within:border-ring">
        <Search className="size-5 shrink-0 text-muted-foreground" aria-hidden="true" />
        <input ref={field} type="text" value={typed} onChange={(e) => change(e.target.value)} onFocus={start} onKeyDown={onKeyDown}
          maxLength={100} enterKeyHint="search" autoComplete="off" autoCorrect="off" spellCheck={false}
          placeholder={students ? "Rechercher un test, un étudiant, un cours…" : "Rechercher un examen, un cours…"} aria-label="Rechercher"
          role="combobox" aria-expanded={Boolean(visible)} aria-controls={listId} aria-autocomplete="list"
          aria-activedescendant={visible && at >= 0 ? `${listId}-${at}` : undefined}
          className="h-full min-w-0 flex-1 text-ellipsis bg-transparent px-3 text-[15px] text-foreground outline-none placeholder:text-muted-foreground" />
        {typed && (
          <button type="button" onClick={() => { change(""); field.current?.focus(); }} aria-label="Effacer la recherche" title="Effacer"
            className={cn("flex size-9 shrink-0 items-center justify-center rounded-full text-muted-foreground hover:text-foreground", focusRing)}>
            <X className="size-4" aria-hidden="true" />
          </button>
        )}
      </div>
      {results}
    </form>
  );
}

// the phone's way to the search
export function SearchShortcut({ className }) {
  const [open, setOpen] = useState(false);
  return (
    <>
      <button type="button" onClick={() => setOpen(true)} aria-label="Rechercher" title="Rechercher" aria-haspopup="dialog" className={className}>
        <Search className="size-[18px]" aria-hidden="true" />
      </button>
      <Sheet open={open} onOpenChange={setOpen}>
        <SheetContent side="top" showCloseButton={false} aria-describedby={undefined} lang="fr" className="h-dvh gap-3 bg-background p-3 font-ui data-[state=open]:duration-200">
          <SheetTitle className="sr-only">Rechercher</SheetTitle>
          <div className="flex min-h-0 flex-1 items-start gap-1">
            <div className="flex h-full min-w-0 flex-1 flex-col"><HeaderSearch panel onLeave={() => setOpen(false)} /></div>
            <button type="button" onClick={() => setOpen(false)} className={cn("h-11 shrink-0 rounded-sm px-2 text-sm font-medium text-primary", focusRing)}>Fermer</button>
          </div>
        </SheetContent>
      </Sheet>
    </>
  );
}

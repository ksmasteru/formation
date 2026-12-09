// The "Tests" tab (DESIGN.md D-59), OWNER and ASSISTANT: the published tests, to review what the
// students sent. Search and filter, then a test opens its page (ExamResults: its stats, the students
// who sent it, each one's copy). Uploading and checking a test is the "Importer des tests" tab.
//
//   ← GET /api/v1/analytics   { exams: [{ examId, title, publishedAt, keyPublished, students, sent, graded, averagePercent }] }
import { useCallback, useEffect, useMemo, useState } from "react";
import { Link } from "react-router-dom";
import { ChevronRight, ClipboardCheck, Search } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { EmptyState, ErrorBanner, ListSkeleton, PageHeader } from "../components/page";
import { Pill } from "../components/exam";
import { ThemeChips } from "../components/themes";
import { BRANCHES, BRANCH_LABEL } from "../lib/themes";
import { STATUS_LABEL, STATUS_TONE, date, dateTime } from "../lib/exams";
import { plural, serverMessage } from "../lib/format";

const strip = (s) => s.normalize("NFD").replace(/\p{Diacritic}/gu, "").toLowerCase();

// by the key: not published yet (the sent copies wait for it), or published (they are graded)
const FILTERS = [
    ["all", "Tous", () => true],
    ["waiting", "Résultats à venir", (e) => !e.keyPublished],
    ["graded", "Résultats publiés", (e) => e.keyPublished],
];

export default function ReviewTests() {
    const [exams, setExams] = useState(null);
    const [error, setError] = useState(null);
    const [query, setQuery] = useState("");
    const [filter, setFilter] = useState("all");
    // a test is in a branch when one of its themes is; a mixed test is in both
    const [branch, setBranch] = useState("ALL");
    const [themeId, setThemeId] = useState("ALL");

    // the tests not published yet (being read, to check, failed): they open on their test's page
    const [drafts, setDrafts] = useState([]);
    const load = useCallback(() => {
        Promise.all([apiClient.get("/api/v1/analytics"), apiClient.get("/api/v1/exams")])
            .then(([a, all]) => { setError(null); setExams(a.data.exams); setDrafts(all.data.filter((e) => e.status !== "PUBLISHED")); })
            .catch((e) => setError(serverMessage(e, "Les tests n'ont pas pu être chargés.")));
    }, []);
    useEffect(load, [load]);

    const shown = useMemo(() => {
        const q = strip(query.trim());
        const keep = FILTERS.find(([key]) => key === filter)[2];
        return (exams ?? []).filter((e) => keep(e) && (!q || strip(e.title).includes(q))
            && (branch === "ALL" || e.themes.some((t) => t.branch === branch))
            && (themeId === "ALL" || e.themes.some((t) => t.id === themeId)));
    }, [exams, query, filter, branch, themeId]);

    // the themes the tests use, in the chosen branch
    const themes = useMemo(() => {
        const seen = new Map();
        (exams ?? []).forEach((e) => e.themes.forEach((t) => seen.set(t.id, t)));
        return [...seen.values()].filter((t) => branch === "ALL" || t.branch === branch).sort((a, b) => a.name.localeCompare(b.name, "fr"));
    }, [exams, branch]);

    return (
        <Layout active="results" wide>
            <PageHeader title="Tests" subtitle="Choisissez un test : ses statistiques, puis les étudiants qui l'ont envoyé et la copie de chacun." />
            <div className="mt-6 space-y-3">
                {error && <ErrorBanner message={error} onRetry={load} />}
                {!exams && !error && <ListSkeleton />}
                {drafts.length > 0 && (
                    <section>
                        <h2 className="text-sm font-semibold text-foreground">À vérifier avant publication · {drafts.length}</h2>
                        <ul className="mt-2 divide-y rounded-lg border border-warn/40 bg-card">
                            {drafts.map((e) => (
                                <li key={e.id}>
                                    <Link to={`/tests/${e.id}`} className="flex items-center gap-3 px-4 py-3 outline-none hover:bg-accent focus-visible:bg-accent">
                                        <div className="min-w-0 flex-1">
                                            <p className="truncate text-sm font-medium text-foreground">{e.title}</p>
                                            <p className="mt-0.5 text-xs text-muted-foreground">
                                                {e.questionCount} {plural(e.questionCount, "question")} · importé le {date(e.createdAt)}
                                            </p>
                                            {e.status === "EXTRACTION_FAILED" && <p className="mt-1 text-xs text-crit">{e.extractionError}</p>}
                                            <ThemeChips themes={e.themes} className="mt-1.5" />
                                        </div>
                                        <Pill tone={STATUS_TONE[e.status]}>{STATUS_LABEL[e.status]}</Pill>
                                        <ChevronRight className="size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
                                    </Link>
                                </li>
                            ))}
                        </ul>
                    </section>
                )}
                {exams?.length === 0 && (
                    <EmptyState icon={<ClipboardCheck className="size-5" />} title="Aucun test publié"
                        hint={<>Importez un test depuis l'onglet <Link to="/tests" className="text-primary hover:underline">Importer des tests</Link>, vérifiez-le, puis publiez-le.</>} />
                )}
                {exams?.length > 0 && drafts.length > 0 && <h2 className="pt-3 text-sm font-semibold text-foreground">Publiés · {exams.length}</h2>}
                {exams?.length > 0 && (
                    <>
                        <div className="flex flex-wrap items-center gap-3">
                            <label className="relative block w-full max-w-sm">
                                <span className="sr-only">Chercher un test</span>
                                <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted-foreground" aria-hidden="true" />
                                <input value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Titre du test"
                                    className="h-9 w-full rounded-md border bg-background pl-9 pr-3 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring" />
                            </label>
                            <div className="inline-flex rounded-md border p-0.5 text-sm" role="group" aria-label="Filtre">
                                {FILTERS.map(([key, label]) => (
                                    <button key={key} type="button" aria-pressed={filter === key} onClick={() => setFilter(key)}
                                        className={`rounded px-3 py-1 outline-none focus-visible:ring-2 focus-visible:ring-ring ${filter === key ? "bg-primary text-primary-foreground" : "text-muted-foreground hover:text-foreground"}`}>
                                        {label}
                                    </button>
                                ))}
                            </div>
                            <div className="inline-flex rounded-md border p-0.5 text-sm" role="group" aria-label="Branche">
                                {["ALL", ...BRANCHES].map((b) => (
                                    <button key={b} type="button" aria-pressed={branch === b} onClick={() => { setBranch(b); setThemeId("ALL"); }}
                                        className={`rounded px-3 py-1 outline-none focus-visible:ring-2 focus-visible:ring-ring ${branch === b ? "bg-primary text-primary-foreground" : "text-muted-foreground hover:text-foreground"}`}>
                                        {b === "ALL" ? "Toutes branches" : BRANCH_LABEL[b]}
                                    </button>
                                ))}
                            </div>
                            {themes.length > 0 && (
                                <select value={themeId} onChange={(e) => setThemeId(e.target.value)} aria-label="Thème"
                                    className="h-9 rounded-md border bg-background px-3 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring">
                                    <option value="ALL">Tous les thèmes</option>
                                    {themes.map((t) => <option key={t.id} value={t.id}>{BRANCH_LABEL[t.branch]} · {t.name}</option>)}
                                </select>
                            )}
                        </div>
                        <ul className="divide-y rounded-lg border bg-card">
                            {shown.map((e) => (
                                <li key={e.examId}>
                                    <Link to={`/resultats/${e.examId}`} className="flex items-center gap-4 px-4 py-3 outline-none hover:bg-accent focus-visible:bg-accent">
                                        <div className="min-w-0 flex-1">
                                            <p className="truncate text-sm font-medium text-foreground">{e.title}</p>
                                            <p className="mt-0.5 text-xs text-muted-foreground">Publié le {date(e.publishedAt)}</p>
                                            <div className="mt-1.5 flex flex-wrap items-center gap-1.5">
                                                <Pill tone={e.keyPublished ? "ok" : e.resultsAt ? "primary" : "warn"}>
                                                    {e.keyPublished ? "Résultats publiés" : e.resultsAt ? `Résultats le ${dateTime(e.resultsAt)}` : "Résultats à programmer"}
                                                </Pill>
                                                <ThemeChips themes={e.themes} />
                                            </div>
                                        </div>
                                        <p className="text-right text-xs text-muted-foreground">
                                            <span className="font-data text-sm text-foreground">{e.sent}/{e.students}</span>
                                            <span className="block">{plural(e.sent, "copie envoyée", "copies envoyées")}</span>
                                        </p>
                                        <p className="w-20 text-right">
                                            <span className="font-data text-sm font-semibold text-foreground">{e.averagePercent == null ? "—" : `${Math.round(e.averagePercent)} %`}</span>
                                            <span className="block text-xs text-muted-foreground">moyenne</span>
                                        </p>
                                        <ChevronRight className="size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
                                    </Link>
                                </li>
                            ))}
                            {shown.length === 0 && <li className="px-4 py-6 text-center text-sm text-muted-foreground">Aucun test ne correspond.</li>}
                        </ul>
                    </>
                )}
            </div>
        </Layout>
    );
}

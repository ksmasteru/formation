// The "Tests" tab (DESIGN.md D-59), OWNER and ASSISTANT: the published tests, to review what the
// students sent. Search and filter, then a test opens its page (ExamResults: its stats, the students
// who sent it, each one's copy). Uploading and checking a test is the "Importer des tests" tab.
//
//   ← GET /api/v1/analytics   { exams: [{ examId, title, publishedAt, keyPublished, students, sent, graded, averagePercent }] }
import { useCallback, useEffect, useMemo, useState } from "react";
import { Link } from "react-router-dom";
import { ChevronRight, ClipboardCheck } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { EmptyState, ErrorBanner, ListSkeleton, PageHeader } from "../components/page";
import { Pill } from "../components/exam";
import { ThemeChips } from "../components/themes";
import { BRANCHES, BRANCH_LABEL } from "../lib/themes";
import { Choices, Count, FilterFrame, FilterRow, FilterSelect, SearchField } from "../components/filters";
import DeskTable, { Figure, TwoLines } from "../components/DeskTable";
import { DESK, useMinWidth } from "../useMinWidth";
import { STATUS_LABEL, STATUS_TONE, date, dateTime } from "../lib/exams";
import { plural, serverMessage, squash } from "../lib/format";

// by the key: not published yet (the sent copies wait for it), or published (they are graded)
const FILTERS = [
    ["all", "Tous", () => true],
    ["waiting", "À venir", (e) => !e.keyPublished],
    ["graded", "Publiés", (e) => e.keyPublished],
];

const percent = (value) => (value == null ? "—" : `${Math.round(value)} %`);

// when the results go out (D-64)
const ResultsPill = ({ e }) => (
    <Pill tone={e.keyPublished ? "ok" : e.resultsAt ? "primary" : "warn"}>
        {e.keyPublished ? "Résultats publiés" : e.resultsAt ? `Résultats le ${dateTime(e.resultsAt)}` : "Résultats à programmer"}
    </Pill>
);

const COLUMNS = [
    { key: "title", label: "Test", width: "minmax(0,2.2fr)", cell: (e) => <TwoLines strong main={e.title} sub={`Publié le ${date(e.publishedAt)}`} /> },
    { key: "themes", label: "Thèmes", width: "minmax(0,1.6fr)", cell: (e) => (e.themes.length ? <ThemeChips themes={e.themes} /> : "—") },
    { key: "results", label: "Résultats", width: "minmax(0,1.3fr)", cell: (e) => <ResultsPill e={e} /> },
    { key: "sent", label: "Copies envoyées", width: "8.5rem", end: true, cell: (e) => <Figure>{e.sent}/{e.students}</Figure> },
    { key: "average", label: "Moyenne", width: "5.5rem", end: true, cell: (e) => <Figure>{percent(e.averagePercent)}</Figure> },
];

// a reading that failed first: it is the one that goes no further on its own
const worstFirst = (a, b) => (b.status === "EXTRACTION_FAILED") - (a.status === "EXTRACTION_FAILED");

export default function ReviewTests() {
    const desk = useMinWidth(DESK);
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
            .then(([a, all]) => { setError(null); setExams(a.data.exams); setDrafts(all.data.filter((e) => e.status !== "PUBLISHED").sort(worstFirst)); })
            .catch((e) => setError(serverMessage(e, "Les tests n'ont pas pu être chargés.")));
    }, []);
    useEffect(load, [load]);

    const shown = useMemo(() => {
        const q = squash(query);
        const keep = FILTERS.find(([key]) => key === filter)[2];
        return (exams ?? []).filter((e) => keep(e) && (!q || squash(e.title).includes(q))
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
        <Layout active="results">
            <PageHeader page="results" title="Tests" subtitle="Les tests publiés, leurs statistiques et la copie de chaque étudiant." />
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
                                        {/* on a phone the status goes under the test, which would be squeezed beside it */}
                                        <div className="flex min-w-0 flex-1 flex-col items-start gap-1.5 sm:flex-row sm:items-center sm:gap-3">
                                            <div className="min-w-0 sm:flex-1">
                                                <p className="[overflow-wrap:anywhere] text-sm font-medium text-foreground">{e.title}</p>
                                                <p className="mt-0.5 text-xs text-muted-foreground">
                                                    {e.questionCount} {plural(e.questionCount, "question")} · importé le {date(e.createdAt)}
                                                </p>
                                                {e.status === "EXTRACTION_FAILED" && <p className="mt-1 text-xs text-crit">{e.extractionError}</p>}
                                                <ThemeChips themes={e.themes} className="mt-1.5" />
                                            </div>
                                            <Pill tone={STATUS_TONE[e.status]}>{STATUS_LABEL[e.status]}</Pill>
                                        </div>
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
                        <FilterFrame>
                            <SearchField label="Chercher un test" placeholder="Titre du test" value={query} onChange={setQuery} />
                            <FilterRow>
                                <Choices label="Résultats" value={filter} onChange={setFilter} options={FILTERS.map(([key, label]) => [key, label])} />
                                <Choices label="Branche" value={branch} onChange={(b) => { setBranch(b); setThemeId("ALL"); }}
                                    options={[["ALL", "Toutes"], ...BRANCHES.map((b) => [b, BRANCH_LABEL[b]])]} />
                                {themes.length > 0 && (
                                    <FilterSelect label="Thème" value={themeId} onChange={setThemeId}>
                                        <option value="ALL">Tous les thèmes</option>
                                        {themes.map((t) => <option key={t.id} value={t.id}>{BRANCH_LABEL[t.branch]} · {t.name}</option>)}
                                    </FilterSelect>
                                )}
                            </FilterRow>
                        </FilterFrame>
                        <Count>{shown.length} {plural(shown.length, "test")}</Count>
                        {desk && <DeskTable label="Tests publiés" columns={COLUMNS} rows={shown} keyOf={(e) => e.examId} to={(e) => `/resultats/${e.examId}`} empty="Aucun test ne correspond." />}
                        {!desk && <ul className="divide-y rounded-lg border bg-card">
                            {shown.map((e) => (
                                <li key={e.examId}>
                                    <Link to={`/resultats/${e.examId}`} className="flex items-center gap-4 px-4 py-3 outline-none hover:bg-accent focus-visible:bg-accent">
                                        <div className="min-w-0 flex-1">
                                            <p className="[overflow-wrap:anywhere] text-sm font-medium text-foreground">{e.title}</p>
                                            <p className="mt-0.5 text-xs text-muted-foreground">Publié le {date(e.publishedAt)}</p>
                                            {/* a phone has no room for the two figures' columns */}
                                            <p className="mt-0.5 text-xs text-muted-foreground sm:hidden">
                                                <span className="font-data text-foreground">{e.sent}/{e.students}</span> {plural(e.sent, "copie envoyée", "copies envoyées")} · moyenne <span className="font-data font-semibold text-foreground">{percent(e.averagePercent)}</span>
                                            </p>
                                            <div className="mt-1.5 flex flex-wrap items-center gap-1.5">
                                                <ResultsPill e={e} />
                                                <ThemeChips themes={e.themes} />
                                            </div>
                                        </div>
                                        <p className="text-right text-xs text-muted-foreground max-sm:hidden">
                                            <span className="font-data text-sm text-foreground">{e.sent}/{e.students}</span>
                                            <span className="block">{plural(e.sent, "copie envoyée", "copies envoyées")}</span>
                                        </p>
                                        <p className="w-20 text-right max-sm:hidden">
                                            <span className="font-data text-sm font-semibold text-foreground">{percent(e.averagePercent)}</span>
                                            <span className="block text-xs text-muted-foreground">moyenne</span>
                                        </p>
                                        <ChevronRight className="size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
                                    </Link>
                                </li>
                            ))}
                            {shown.length === 0 && <li className="px-4 py-6 text-center text-sm text-muted-foreground">Aucun test ne correspond.</li>}
                        </ul>}
                    </>
                )}
            </div>
        </Layout>
    );
}

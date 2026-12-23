// The Students tab (DESIGN.md D-58), OWNER and ASSISTANT: every student of the formation, how many of
// the published tests each one sent and their average on the graded ones; a student opens their page.
//
//   list ← GET /api/v1/students   [{ studentId, name, email, published, submitted, graded, averagePercent, lastSubmittedAt }]
import { useCallback, useEffect, useMemo, useState } from "react";
import { Link } from "react-router-dom";
import { ChevronRight, GraduationCap } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { EmptyState, ErrorBanner, ListSkeleton, PageHeader } from "../components/page";
import { Count, FilterFrame, SearchField } from "../components/filters";
import DeskTable, { Figure, TwoLines } from "../components/DeskTable";
import { DESK, useMinWidth } from "../useMinWidth";
import { date } from "../lib/exams";
import { plural, serverMessage, squash } from "../lib/format";

const COLUMNS = [
    { key: "name", label: "Étudiant", width: "minmax(0,2fr)", cell: (s) => <TwoLines strong main={s.name} sub={s.email} /> },
    { key: "last", label: "Dernier envoi", width: "minmax(0,1fr)", cell: (s) => (s.lastSubmittedAt ? date(s.lastSubmittedAt) : "—") },
    { key: "sent", label: "Tests envoyés", width: "8rem", end: true, cell: (s) => <Figure>{s.submitted}/{s.published}</Figure> },
    { key: "graded", label: "Corrigés", width: "6rem", end: true, cell: (s) => <Figure>{s.graded}</Figure> },
    { key: "average", label: "Moyenne", width: "6rem", end: true, cell: (s) => <Figure>{s.averagePercent == null ? "—" : `${Math.round(s.averagePercent)} %`}</Figure> },
];

export default function Students() {
    const [students, setStudents] = useState(null);
    const [error, setError] = useState(null);
    const [query, setQuery] = useState("");
    const desk = useMinWidth(DESK);

    const load = useCallback(() => {
        apiClient.get("/api/v1/students").then((r) => { setError(null); setStudents(r.data); })
            .catch((e) => setError(serverMessage(e, "Les étudiants n'ont pas pu être chargés.")));
    }, []);
    useEffect(load, [load]);

    const shown = useMemo(() => {
        const q = squash(query);
        return (students ?? []).filter((s) => !q || squash(`${s.name} ${s.email}`).includes(q));
    }, [students, query]);

    return (
        <Layout active="students">
            <PageHeader page="students" title="Étudiants" subtitle="Les étudiants de votre formation, leurs tests envoyés et leur moyenne." />
            <div className="mt-6 space-y-3">
                {error && <ErrorBanner message={error} onRetry={load} />}
                {!students && !error && <ListSkeleton />}
                {students?.length === 0 && (
                    <EmptyState icon={<GraduationCap className="size-5" />} title="Aucun étudiant"
                        hint="Les comptes étudiants sont créés par l'administrateur de la plateforme, qui les rattache à votre formation." />
                )}
                {students?.length > 0 && (
                    <>
                        <FilterFrame><SearchField label="Chercher un étudiant" placeholder="Nom ou e-mail" value={query} onChange={setQuery} /></FilterFrame>
                        <Count>{shown.length} {plural(shown.length, "étudiant")}</Count>
                        {desk && <DeskTable label="Étudiants" columns={COLUMNS} rows={shown} keyOf={(s) => s.studentId} to={(s) => `/etudiants/${s.studentId}`} empty="Aucun étudiant ne correspond." />}
                        {!desk && <ul className="divide-y rounded-lg border bg-card">
                            {shown.map((s) => (
                                <li key={s.studentId}>
                                    <Link to={`/etudiants/${s.studentId}`} className="flex items-center gap-4 px-4 py-3 outline-none hover:bg-accent focus-visible:bg-accent">
                                        <div className="min-w-0 flex-1">
                                            <p className="[overflow-wrap:anywhere] text-sm font-medium text-foreground">{s.name}</p>
                                            <p className="truncate text-xs text-muted-foreground">
                                                {s.email}{s.lastSubmittedAt && ` · dernier envoi le ${date(s.lastSubmittedAt)}`}
                                            </p>
                                        </div>
                                        <p className="hidden text-right text-xs text-muted-foreground sm:block">
                                            <span className="font-data text-sm text-foreground">{s.submitted}/{s.published}</span> {plural(s.published, "test envoyé", "tests envoyés")}
                                        </p>
                                        <p className="w-20 text-right">
                                            <span className="font-data text-sm font-semibold text-foreground">{s.averagePercent == null ? "—" : `${Math.round(s.averagePercent)} %`}</span>
                                            <span className="block text-xs text-muted-foreground">moyenne</span>
                                        </p>
                                        <ChevronRight className="size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
                                    </Link>
                                </li>
                            ))}
                            {shown.length === 0 && <li className="px-4 py-6 text-center text-sm text-muted-foreground">Aucun étudiant ne correspond.</li>}
                        </ul>}
                    </>
                )}
            </div>
        </Layout>
    );
}

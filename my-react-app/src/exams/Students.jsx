// The Students tab (DESIGN.md D-58), OWNER and ASSISTANT: every student of the formation, how many of
// the published tests each one sent and their average on the graded ones; a student opens their page.
//
//   list ← GET /api/v1/students   [{ studentId, name, email, published, submitted, graded, averagePercent, lastSubmittedAt }]
import { useCallback, useEffect, useMemo, useState } from "react";
import { Link } from "react-router-dom";
import { ChevronRight, GraduationCap, Search } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { EmptyState, ErrorBanner, ListSkeleton, PageHeader } from "../components/page";
import { date } from "../lib/exams";
import { plural, serverMessage } from "../lib/format";

const strip = (s) => s.normalize("NFD").replace(/\p{Diacritic}/gu, "").toLowerCase();

export default function Students() {
    const [students, setStudents] = useState(null);
    const [error, setError] = useState(null);
    const [query, setQuery] = useState("");

    const load = useCallback(() => {
        apiClient.get("/api/v1/students").then((r) => { setError(null); setStudents(r.data); })
            .catch((e) => setError(serverMessage(e, "Les étudiants n'ont pas pu être chargés.")));
    }, []);
    useEffect(load, [load]);

    const shown = useMemo(() => {
        const q = strip(query.trim());
        return (students ?? []).filter((s) => !q || strip(`${s.name} ${s.email}`).includes(q));
    }, [students, query]);

    return (
        <Layout active="students" wide>
            <PageHeader title="Étudiants" subtitle="Les étudiants de votre formation : ouvrez-en un pour voir chacun de ses tests et ses réponses." />
            <div className="mt-6 space-y-3">
                {error && <ErrorBanner message={error} onRetry={load} />}
                {!students && !error && <ListSkeleton />}
                {students?.length === 0 && (
                    <EmptyState icon={<GraduationCap className="size-5" />} title="Aucun étudiant"
                        hint="Les comptes étudiants sont créés par l'administrateur de la plateforme, qui les rattache à votre formation." />
                )}
                {students?.length > 0 && (
                    <>
                        <label className="relative block max-w-sm">
                            <span className="sr-only">Chercher un étudiant</span>
                            <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted-foreground" aria-hidden="true" />
                            <input value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Nom ou e-mail"
                                className="h-9 w-full rounded-md border bg-background pl-9 pr-3 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring" />
                        </label>
                        <ul className="divide-y rounded-lg border bg-card">
                            {shown.map((s) => (
                                <li key={s.studentId}>
                                    <Link to={`/etudiants/${s.studentId}`} className="flex items-center gap-4 px-4 py-3 outline-none hover:bg-accent focus-visible:bg-accent">
                                        <div className="min-w-0 flex-1">
                                            <p className="truncate text-sm font-medium text-foreground">{s.name}</p>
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
                        </ul>
                    </>
                )}
            </div>
        </Layout>
    );
}

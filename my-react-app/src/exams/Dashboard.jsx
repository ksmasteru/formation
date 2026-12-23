// The trainer's dashboard (DESIGN.md rule 8, D-45): where the formation's students fail, so the
// trainer knows which lessons to reinforce: per topic across the exams, the worst questions, and
// each published exam's participation and average. Official submissions only.
import { useCallback, useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { ChevronRight, LayoutDashboard } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { EmptyState, ErrorBanner, ListSkeleton, PageHeader } from "../components/page";
import { Pill, RateBars, StatTile } from "../components/exam";
import DeskTable, { Figure, TwoLines } from "../components/DeskTable";
import { DESK, useMinWidth } from "../useMinWidth";
import { rate } from "../lib/exams";
import { plural, serverMessage } from "../lib/format";

const percent = (value) => (value == null ? "—" : `${Math.round(value)} %`);

const COLUMNS = [
    { key: "title", label: "Test", width: "minmax(0,2.5fr)", cell: (e) => <TwoLines strong main={e.title} /> },
    { key: "key", label: "Corrigé", width: "minmax(0,1fr)", cell: (e) => <Pill tone={e.keyPublished ? "ok" : "neutral"}>{e.keyPublished ? "Publié" : "À publier"}</Pill> },
    { key: "graded", label: "Copies corrigées", width: "9rem", end: true, cell: (e) => <Figure>{e.graded}/{e.students}</Figure> },
    { key: "average", label: "Moyenne", width: "6rem", end: true, cell: (e) => <Figure>{percent(e.averagePercent)}</Figure> },
];

export default function Dashboard() {
    const desk = useMinWidth(DESK);
    const [data, setData] = useState(null);
    const [error, setError] = useState(null);
    const load = useCallback(() => {
        apiClient.get("/api/v1/analytics").then((r) => { setError(null); setData(r.data); })
            .catch((e) => setError(serverMessage(e, "Le tableau de bord n'a pas pu être chargé.")));
    }, []);
    useEffect(load, [load]);

    const graded = data?.exams.reduce((n, e) => n + e.graded, 0) ?? 0;
    const averages = data?.exams.filter((e) => e.averagePercent != null) ?? [];
    const mean = averages.length ? averages.reduce((s, e) => s + e.averagePercent, 0) / averages.length : null;
    return (
        <Layout active="dashboard">
            <PageHeader page="dashboard" title="Tableau de bord" subtitle="Les thèmes et les questions où vos étudiants se trompent le plus, sur leurs notes officielles." />
            {error && <div className="mt-4"><ErrorBanner message={error} onRetry={load} /></div>}
            {!data && !error && <div className="mt-4"><ListSkeleton /></div>}
            {data && (
                <>
                    <div className="mt-5 grid grid-cols-2 gap-2 sm:grid-cols-4">
                        <StatTile label="Étudiants" value={data.students} />
                        <StatTile label="Tests publiés" value={data.exams.length} />
                        <StatTile label="Copies corrigées" value={graded} />
                        <StatTile label="Moyenne des tests" value={percent(mean)} />
                    </div>
                    {graded === 0 ? (
                        <div className="mt-6"><EmptyState icon={<LayoutDashboard className="size-5" />} title="Pas encore de copie corrigée"
                            hint="Publiez un test et son corrigé : les statistiques apparaissent dès que les étudiants se font corriger." /></div>
                    ) : (
                        <div className="mt-8 grid grid-cols-1 gap-8 lg:grid-cols-2">
                            <section>
                                <h2 className="text-sm font-semibold text-foreground">Thèmes à renforcer</h2>
                                <p className="mt-0.5 text-xs text-muted-foreground">Part des réponses fausses ou vides, tous tests confondus.</p>
                                <div className="mt-3 rounded-lg border bg-card p-4">
                                    <RateBars rows={data.topics.map((t) => ({ key: t.topic, label: t.topic, value: t.wrongRate,
                                        sub: `${t.questions} ${plural(t.questions, "question")} · ${t.answers} ${plural(t.answers, "réponse")}`,
                                        detail: `${rate(t.wrongRate)} des réponses fausses ou vides (${t.wrong} sur ${t.answers})` }))}
                                        valueLabel={(r) => rate(r.value)} />
                                </div>
                            </section>
                            <section>
                                <h2 className="text-sm font-semibold text-foreground">Questions les plus ratées</h2>
                                <p className="mt-0.5 text-xs text-muted-foreground">« 60 % » : 60 % des étudiants corrigés se sont trompés ou n'ont pas répondu.</p>
                                <div className="mt-3 rounded-lg border bg-card p-4">
                                    <RateBars rows={data.worstQuestions.map((q) => ({ key: `${q.examId}-${q.no}`, value: q.wrongRate, q,
                                        sub: `${q.examTitle} · Q${q.no}${q.topic ? ` · ${q.topic}` : ""}`,
                                        detail: `${rate(q.wrongRate)} des ${q.graded} ${plural(q.graded, "étudiant corrigé", "étudiants corrigés")} se sont trompés` }))}
                                        renderLabel={(r) => <Link to={`/resultats/${r.q.examId}`} className="line-clamp-2 hover:underline">{r.q.stem}</Link>}
                                        valueLabel={(r) => rate(r.value)} />
                                </div>
                            </section>
                        </div>
                    )}
                    <section className="mt-8">
                        <h2 className="text-sm font-semibold text-foreground">Tests publiés</h2>
                        {desk && <DeskTable className="mt-2" label="Tests publiés" columns={COLUMNS} rows={data.exams} keyOf={(e) => e.examId} to={(e) => `/resultats/${e.examId}`}
                            empty={<>Aucun test publié. <Link to="/tests" className="text-primary hover:underline">Importer un test</Link></>} />}
                        {!desk && <ul className="mt-2 divide-y rounded-lg border bg-card">
                            {data.exams.map((e) => (
                                <li key={e.examId}>
                                    <Link to={`/resultats/${e.examId}`} className="flex items-center gap-3 px-4 py-3 hover:bg-accent">
                                        {/* on a phone the status goes under the name, which would be squeezed beside it */}
                                        <div className="flex min-w-0 flex-1 flex-col items-start gap-1.5 sm:flex-row sm:items-center sm:gap-3">
                                            <div className="min-w-0 sm:flex-1">
                                                <p className="[overflow-wrap:anywhere] text-sm font-medium text-foreground">{e.title}</p>
                                                <p className="text-xs text-muted-foreground">{e.graded}/{e.students} {plural(e.graded, "corrigé")}</p>
                                            </div>
                                            {!e.keyPublished && <Pill>Corrigé à publier</Pill>}
                                        </div>
                                        <span className="shrink-0 text-right sm:w-16 font-data text-sm font-semibold text-foreground">{percent(e.averagePercent)}</span>
                                        <ChevronRight className="size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
                                    </Link>
                                </li>
                            ))}
                            {data.exams.length === 0 && <li className="px-4 py-6 text-center text-sm text-muted-foreground">Aucun test publié. <Link to="/tests" className="text-primary hover:underline">Importer un test</Link></li>}
                        </ul>}
                    </section>
                </>
            )}
        </Layout>
    );
}

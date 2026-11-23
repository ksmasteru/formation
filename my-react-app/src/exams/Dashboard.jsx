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
import { rate } from "../lib/exams";
import { plural, serverMessage } from "../lib/format";

export default function Dashboard() {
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
        <Layout active="dashboard" wide>
            <PageHeader title="Tableau de bord" subtitle="Où vos étudiants se trompent le plus, pour savoir quels cours renforcer. Notes officielles seulement." />
            {error && <div className="mt-4"><ErrorBanner message={error} onRetry={load} /></div>}
            {!data && !error && <div className="mt-4"><ListSkeleton /></div>}
            {data && (
                <>
                    <div className="mt-5 grid grid-cols-2 gap-2 sm:grid-cols-4">
                        <StatTile label="Étudiants" value={data.students} />
                        <StatTile label="Tests publiés" value={data.exams.length} />
                        <StatTile label="Copies corrigées" value={graded} />
                        <StatTile label="Moyenne des tests" value={mean == null ? "—" : `${Math.round(mean)} %`} />
                    </div>
                    {graded === 0 ? (
                        <div className="mt-6"><EmptyState icon={<LayoutDashboard className="size-5" />} title="Pas encore de copie corrigée"
                            hint="Publiez un test et son corrigé : les statistiques apparaissent dès que les étudiants se font corriger." /></div>
                    ) : (
                        <div className="mt-8 grid gap-8 lg:grid-cols-2">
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
                                        renderLabel={(r) => <Link to={`/tests/${r.q.examId}/resultats`} className="line-clamp-2 hover:underline">{r.q.stem}</Link>}
                                        valueLabel={(r) => rate(r.value)} />
                                </div>
                            </section>
                        </div>
                    )}
                    <section className="mt-8">
                        <h2 className="text-sm font-semibold text-foreground">Tests publiés</h2>
                        <ul className="mt-2 divide-y rounded-lg border bg-card">
                            {data.exams.map((e) => (
                                <li key={e.examId}>
                                    <Link to={`/tests/${e.examId}/resultats`} className="flex items-center gap-3 px-4 py-3 hover:bg-accent">
                                        <div className="min-w-0 flex-1">
                                            <p className="truncate text-sm font-medium text-foreground">{e.title}</p>
                                            <p className="text-xs text-muted-foreground">{e.graded}/{e.students} {plural(e.graded, "corrigé")}</p>
                                        </div>
                                        {!e.keyPublished && <Pill>Corrigé à publier</Pill>}
                                        <span className="w-16 text-right font-data text-sm font-semibold text-foreground">{e.averagePercent == null ? "—" : `${Math.round(e.averagePercent)} %`}</span>
                                        <ChevronRight className="size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
                                    </Link>
                                </li>
                            ))}
                            {data.exams.length === 0 && <li className="px-4 py-6 text-center text-sm text-muted-foreground">Aucun test publié. <Link to="/tests" className="text-primary hover:underline">Créer un test</Link></li>}
                        </ul>
                    </section>
                </>
            )}
        </Layout>
    );
}

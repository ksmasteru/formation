// A test's results for the trainer (DESIGN.md rule 8, D-45): each student's status and score (their
// answers one click away), the CSV, and where the students went wrong, question by question.
import { useCallback, useEffect, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { ArrowLeft, ChevronRight, Download } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { ErrorBanner, ListSkeleton } from "../components/page";
import { Button } from "@/components/ui/button";
import { Pill, RateBars, Score, StatTile } from "../components/exam";
import { dateTime, download, rate } from "../lib/exams";
import { plural, serverMessage } from "../lib/format";

const STATUS = { GRADED: ["ok", "Corrigé"], IN_PROGRESS: ["warn", "En cours"], NOT_STARTED: ["neutral", "Non commencé"] };

export default function ExamResults() {
    const { id } = useParams();
    const [results, setResults] = useState(null);
    const [analytics, setAnalytics] = useState(null);
    const [error, setError] = useState(null);
    const load = useCallback(() => {
        Promise.all([apiClient.get(`/api/v1/exams/${id}/results`), apiClient.get(`/api/v1/exams/${id}/analytics`)])
            .then(([r, a]) => { setError(null); setResults(r.data); setAnalytics(a.data); })
            .catch((e) => setError(serverMessage(e, "Les résultats n'ont pas pu être chargés.")));
    }, [id]);
    useEffect(load, [load]);

    return (
        <Layout active="tests" wide>
            <Link to={`/tests/${id}`} className="inline-flex items-center gap-1 text-sm text-muted-foreground hover:text-foreground"><ArrowLeft className="size-4" aria-hidden="true" />Le test</Link>
            {error && <div className="mt-4"><ErrorBanner message={error} onRetry={load} /></div>}
            {!results && !error && <div className="mt-4"><ListSkeleton /></div>}
            {results && analytics && (
                <>
                    <header className="mt-3 flex flex-wrap items-start justify-between gap-3">
                        <div>
                            <h1 className="text-xl font-semibold tracking-tight text-foreground">{results.title} : résultats</h1>
                            {!results.keyPublished && <p className="mt-1 text-sm text-muted-foreground">Le corrigé n'est pas publié : personne ne peut encore être corrigé.</p>}
                        </div>
                        <Button variant="outline" size="sm" onClick={() => download(`/api/v1/exams/${id}/results.csv`, "resultats.csv")}>
                            <Download aria-hidden="true" />Exporter (Excel)
                        </Button>
                    </header>
                    <div className="mt-5 grid grid-cols-2 gap-2 sm:grid-cols-4">
                        <StatTile label="Corrigés" value={`${results.graded}/${results.students}`} hint={`${plural(results.students, "étudiant")} dans la formation`} />
                        <StatTile label="En cours" value={results.inProgress} />
                        <StatTile label="Moyenne" value={results.averagePercent == null ? "—" : `${Math.round(results.averagePercent)} %`} />
                        <StatTile label="Question la plus ratée" value={analytics.questions[0]?.wrongRate == null ? "—" : `n° ${analytics.questions[0].no}`}
                            hint={analytics.questions[0]?.wrongRate == null ? null : `${rate(analytics.questions[0].wrongRate)} d'erreurs`} />
                    </div>

                    <section className="mt-8">
                        <h2 className="text-sm font-semibold text-foreground">Étudiants</h2>
                        <ul className="mt-2 divide-y rounded-lg border bg-card">
                            {results.rows.map((r) => {
                                const [tone, label] = STATUS[r.status];
                                const content = (
                                    <>
                                        <div className="min-w-0 flex-1">
                                            <p className="truncate text-sm font-medium text-foreground">{r.name}</p>
                                            <p className="truncate text-xs text-muted-foreground">{r.email}{r.gradedAt && ` · ${dateTime(r.gradedAt)}`}</p>
                                        </div>
                                        <Pill tone={tone}>{label}</Pill>
                                        <span className="w-24 text-right">{r.status === "GRADED" && <Score score={r.score} total={r.total} />}</span>
                                        <ChevronRight className={`size-4 shrink-0 ${r.status === "NOT_STARTED" ? "invisible" : "text-muted-foreground"}`} aria-hidden="true" />
                                    </>
                                );
                                return (
                                    <li key={r.studentId}>
                                        {r.status === "NOT_STARTED"
                                            ? <div className="flex items-center gap-3 px-4 py-3">{content}</div>
                                            : <Link to={`/tests/${id}/resultats/${r.studentId}`} className="flex items-center gap-3 px-4 py-3 hover:bg-accent">{content}</Link>}
                                    </li>
                                );
                            })}
                            {results.rows.length === 0 && <li className="px-4 py-6 text-center text-sm text-muted-foreground">Aucun étudiant dans la formation.</li>}
                        </ul>
                    </section>

                    <QuestionAnalytics analytics={analytics} />
                </>
            )}
        </Layout>
    );
}

// per question, worst first: % of the graded students who got it wrong (blank counts as wrong), the
// most chosen wrong answer, and each option's share
export function QuestionAnalytics({ analytics }) {
    const rated = analytics.questions.filter((q) => q.wrongRate != null);
    if (analytics.graded === 0)
        return <p className="mt-8 rounded-md border border-dashed px-4 py-6 text-center text-sm text-muted-foreground">Les statistiques apparaîtront après les premières copies corrigées.</p>;
    return (
        <>
            {analytics.topics.length > 0 && (
                <section className="mt-8">
                    <h2 className="text-sm font-semibold text-foreground">Par thème</h2>
                    <p className="mt-0.5 text-xs text-muted-foreground">Part des réponses fausses ou vides, sur les copies corrigées.</p>
                    <div className="mt-3 rounded-lg border bg-card p-4">
                        <RateBars rows={analytics.topics.map((t) => ({ key: t.topic, label: t.topic, value: t.wrongRate,
                            sub: `${t.questions} ${plural(t.questions, "question")} · ${t.answers} ${plural(t.answers, "réponse")}`,
                            detail: `${t.wrong} ${plural(t.wrong, "réponse fausse ou vide", "réponses fausses ou vides")} sur ${t.answers}` }))}
                            valueLabel={(r) => rate(r.value)} />
                    </div>
                </section>
            )}
            <section className="mt-8">
                <h2 className="text-sm font-semibold text-foreground">Question par question</h2>
                <p className="mt-0.5 text-xs text-muted-foreground">Sur {analytics.graded} {plural(analytics.graded, "copie corrigée", "copies corrigées")}, les plus ratées d'abord. La pratique n'est jamais comptée.</p>
                <ol className="mt-3 space-y-3">
                    {rated.map((q) => (
                        <li key={q.no} className="rounded-lg border bg-card p-4">
                            <div className="flex items-start justify-between gap-3">
                                <p className="text-sm text-foreground"><span className="font-data text-xs text-subtle">Q{q.no}{q.topic && ` · ${q.topic}`}</span><br />{q.stem}</p>
                                <p className="shrink-0 text-right">
                                    <span className="block font-data text-lg font-semibold text-foreground">{rate(q.wrongRate)}</span>
                                    <span className="text-xs text-muted-foreground">d'erreurs</span>
                                </p>
                            </div>
                            <p className="mt-1 text-xs text-muted-foreground">
                                {q.wrong + q.blank} {plural(q.wrong + q.blank, "étudiant")} sur {q.graded} · bonne réponse {q.correct}
                                {q.topWrongAnswer && ` · réponse fausse la plus fréquente : ${q.topWrongAnswer} (${q.topWrongCount})`}
                                {q.blank > 0 && ` · ${q.blank} sans réponse`}
                            </p>
                            <div className="mt-3">
                                <RateBars rows={Object.entries(q.choices).map(([l, n]) => ({ key: l, value: q.graded ? n / q.graded : 0,
                                    label: <>{l}{q.correct?.includes(l) && <span className="ml-2 text-xs font-medium text-ok">✓ bonne réponse</span>}</>,
                                    detail: `${n} ${plural(n, "étudiant")} ${plural(n, "a", "ont")} coché ${l}` }))}
                                    valueLabel={(r) => rate(r.value)} />
                            </div>
                        </li>
                    ))}
                </ol>
            </section>
        </>
    );
}

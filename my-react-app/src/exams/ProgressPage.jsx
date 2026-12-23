// "Ma progression" (DESIGN.md rule 12): the official score of each exam and the practice history,
// with a small trend of the practice scores.
import { useCallback, useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { TrendingUp } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { EmptyState, ErrorBanner, ListSkeleton, PageHeader } from "../components/page";
import { Pill, Score, ScoreTrend, StatTile } from "../components/exam";
import { dateTime, percent, scoreText } from "../lib/exams";
import { plural, serverMessage } from "../lib/format";

export default function ProgressPage() {
    const [progress, setProgress] = useState(null);
    const [error, setError] = useState(null);
    const load = useCallback(() => {
        apiClient.get("/api/v1/me/progress").then((r) => { setError(null); setProgress(r.data); })
            .catch((e) => setError(serverMessage(e, "Votre progression n'a pas pu être chargée.")));
    }, []);
    useEffect(load, [load]);

    const practised = progress?.rows.reduce((n, r) => n + r.practiceCount, 0) ?? 0;
    return (
        <Layout active="progress">
            <PageHeader page="progress" title="Ma progression" subtitle="Vos notes officielles et vos entraînements, test par test." />
            {error && <div className="mt-4"><ErrorBanner message={error} onRetry={load} /></div>}
            {!progress && !error && <div className="mt-4"><ListSkeleton /></div>}
            {progress && (
                <>
                    <div className="mt-5 grid max-w-3xl grid-cols-3 gap-2">
                        <StatTile label="Moyenne officielle" value={progress.averagePercent == null ? "—" : `${Math.round(progress.averagePercent)} %`} />
                        <StatTile label="Tests corrigés" value={`${progress.graded}/${progress.exams}`} />
                        <StatTile label="Entraînements" value={practised} />
                    </div>
                    {progress.exams === 0 && (
                        <div className="mt-5"><EmptyState icon={<TrendingUp className="size-5" />} title="Pas encore de note" hint="Vos notes apparaîtront ici après votre premier examen corrigé." /></div>
                    )}
                    <div className="mt-5 grid grid-cols-1 gap-3 xl:grid-cols-2 xl:items-start">
                        {progress.rows.map((r) => {
                            const s = r.submission;
                            const graded = s?.status === "GRADED";
                            return (
                                <article key={r.examId} className="rounded-lg border bg-card p-4">
                                    <div className="flex items-start justify-between gap-3">
                                        <div className="min-w-0">
                                            <p className="[overflow-wrap:anywhere] font-medium text-foreground">{r.title}</p>
                                            <div className="mt-1 text-xs text-muted-foreground">
                                                {graded ? <>Note officielle <Score score={s.score} total={s.total} className="text-xs" /></>
                                                    : <Pill tone={!s ? "primary" : s.status === "SUBMITTED" ? "neutral" : "warn"}>
                                                        {!s ? "À faire" : s.status === "SUBMITTED" ? "Envoyé · en attente des résultats" : "En cours"}</Pill>}
                                            </div>
                                        </div>
                                        <Link to={graded ? `/examens/${r.examId}/rapport` : `/examens/${r.examId}`}
                                            className="shrink-0 text-sm font-medium text-primary hover:underline">{graded ? "Rapport" : s?.status === "SUBMITTED" ? "Voir" : "Continuer"}</Link>
                                    </div>
                                    {r.practiceCount > 0 && (
                                        <div className="mt-3 flex items-end justify-between gap-4 border-t pt-3">
                                            <div className="text-xs text-muted-foreground">
                                                <p>{r.practiceCount} {plural(r.practiceCount, "entraînement")}</p>
                                                {r.practiceBest && <p className="mt-0.5">Meilleur <Score score={r.practiceBest.score} total={r.practiceBest.total} className="text-xs" /></p>}
                                                <p className="mt-0.5">Dernier{r.practiceLast.mistakes && " (mes erreurs)"} <Score score={r.practiceLast.score} total={r.practiceLast.total} className="text-xs" /></p>
                                            </div>
                                            {/* whole-test attempts only: a session on my mistakes (D-68) is out of a few questions */}
                                            {r.practice.some((p) => !p.mistakes) && (
                                                <ScoreTrend label={`Notes d'entraînement de ${r.title}`}
                                                    scores={r.practice.filter((p) => !p.mistakes).slice(-20).map((p) => ({ key: p.attemptId, value: percent(p.score, p.total) ?? 0,
                                                        detail: `${scoreText(p.score, p.total)} · ${dateTime(p.gradedAt)}` }))} />
                                            )}
                                        </div>
                                    )}
                                </article>
                            );
                        })}
                    </div>
                </>
            )}
        </Layout>
    );
}

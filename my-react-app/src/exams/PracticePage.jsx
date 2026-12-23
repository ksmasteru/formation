// The "Entraînement" tab (DESIGN.md rule 5, D-44): the exams the student was graded on, each with
// "S'entraîner" (a blank attempt, or the one still open), "S'entraîner sur mes erreurs" (only the
// questions wrong or blank in the latest correction, D-68) and its past scores; "Au hasard" picks one.
import { useCallback, useEffect, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { ChevronRight, Dumbbell, History, Shuffle, Target } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { EmptyState, ErrorBanner, ListSkeleton, PageHeader } from "../components/page";
import { Button } from "@/components/ui/button";
import { Score } from "../components/exam";
import { dateTime } from "../lib/exams";
import { plural, serverMessage } from "../lib/format";

export default function PracticePage() {
    const navigate = useNavigate();
    const [progress, setProgress] = useState(null);
    const [error, setError] = useState(null);
    const [busy, setBusy] = useState(null);
    const [open, setOpen] = useState(null);

    const load = useCallback(() => {
        apiClient.get("/api/v1/me/progress").then((r) => { setError(null); setProgress(r.data); })
            .catch((e) => setError(serverMessage(e, "L'entraînement n'a pas pu être chargé.")));
    }, []);
    useEffect(load, [load]);

    // mistakes: "S'entraîner sur mes erreurs" (D-68), the questions wrong or blank in the latest correction
    const start = async (examId, mistakes = false) => {
        setBusy(examId ?? "random");
        try {
            const { data } = examId
                ? await apiClient.post(`/api/v1/exams/${examId}/practice${mistakes ? "/mistakes" : ""}`)
                    .then((r) => ({ data: { examId, attempt: r.data } }))
                : await apiClient.post("/api/v1/practice/random");
            navigate(`/entrainement/${data.examId}/${data.attempt.id}`);
        } catch (e) {
            setError(serverMessage(e, "L'entraînement n'a pas pu commencer."));
            setBusy(null);
        }
    };

    const exams = progress?.rows.filter((r) => r.submission?.status === "GRADED") ?? [];
    return (
        <Layout active="practice">
            <PageHeader page="practice" title="Entraînement" subtitle="Vos tests corrigés, à repasser autant de fois que vous voulez ; vous seul voyez ces notes.">
                {exams.length > 0 && <Button onClick={() => start(null)} disabled={busy != null}><Shuffle aria-hidden="true" />Au hasard</Button>}
            </PageHeader>
            <div className="mt-5 space-y-3">
                {error && <ErrorBanner message={error} onRetry={load} />}
                {!progress && !error && <ListSkeleton />}
                {progress && exams.length === 0 && (
                    <EmptyState icon={<Dumbbell className="size-5" />} title="Rien à repasser pour l'instant"
                        hint="Un test apparaît ici une fois que vous l'avez passé et fait corriger dans l'onglet Examens." />
                )}
                {exams.length > 0 && <div className="grid grid-cols-1 gap-3 xl:grid-cols-2 xl:items-start">{exams.map((r) => (
                    <article key={r.examId} className="rounded-lg border bg-card p-4">
                        <div className="min-w-0">
                            <Link to={`/examens/${r.examId}/rapport`} className="font-medium text-foreground hover:underline">{r.title}</Link>
                            {r.practiceCount === 0 ? (
                                <p className="mt-1 text-xs text-muted-foreground">
                                    Pas encore d'entraînement · note officielle <Score score={r.submission.score} total={r.submission.total} className="text-xs" />
                                </p>
                            ) : (
                                <>
                                    <p className="mt-1 text-xs text-muted-foreground">
                                        Dernier entraînement{r.practiceLast.mistakes && " (mes erreurs)"} <Score score={r.practiceLast.score} total={r.practiceLast.total} className="text-xs" /> · {dateTime(r.practiceLast.gradedAt)}
                                    </p>
                                    <p className="mt-0.5 text-xs text-muted-foreground">
                                        {r.practiceCount} {plural(r.practiceCount, "entraînement")}
                                        {r.practiceBest && <> · meilleur <Score score={r.practiceBest.score} total={r.practiceBest.total} className="text-xs" /></>}
                                        {" "}· note officielle <Score score={r.submission.score} total={r.submission.total} className="text-xs" />
                                    </p>
                                </>
                            )}
                        </div>
                        <div className="mt-3 flex flex-wrap gap-2">
                            <Button size="sm" onClick={() => start(r.examId)} disabled={busy != null}><Dumbbell aria-hidden="true" />S'entraîner</Button>
                            <Button size="sm" variant="outline" onClick={() => start(r.examId, true)} disabled={busy != null || r.mistakesToReview === 0}
                                title={r.mistakesToReview === 0 ? "Aucune erreur à retravailler : votre dernière correction est sans faute." : undefined}>
                                <Target aria-hidden="true" />S'entraîner sur mes erreurs
                                {r.mistakesToReview > 0 && <span className="font-data text-xs text-muted-foreground">({r.mistakesToReview})</span>}
                            </Button>
                        </div>
                        {r.practiceCount > 0 && (
                            <div className="mt-3 border-t pt-2">
                                <button type="button" onClick={() => setOpen(open === r.examId ? null : r.examId)}
                                    className="flex items-center gap-1 text-xs font-medium text-muted-foreground hover:text-foreground" aria-expanded={open === r.examId}>
                                    <History className="size-3.5" aria-hidden="true" />Historique
                                </button>
                                {open === r.examId && (
                                    <ul className="mt-2 divide-y">
                                        {[...r.practice].reverse().map((p) => (
                                            <li key={p.attemptId}>
                                                <Link to={`/entrainement/${r.examId}/${p.attemptId}/rapport`} className="flex items-center justify-between gap-3 py-2 text-sm hover:bg-accent">
                                                    <span className="text-muted-foreground">
                                                        {dateTime(p.gradedAt)}{p.mistakes && <span className="ml-2 rounded bg-warn/10 px-1.5 py-0.5 text-xs text-warn">Mes erreurs</span>}
                                                    </span>
                                                    <span className="flex items-center gap-2"><Score score={p.score} total={p.total} /><ChevronRight className="size-4 text-muted-foreground" aria-hidden="true" /></span>
                                                </Link>
                                            </li>
                                        ))}
                                    </ul>
                                )}
                            </div>
                        )}
                    </article>
                ))}</div>}
            </div>
        </Layout>
    );
}

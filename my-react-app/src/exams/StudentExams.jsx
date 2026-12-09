// The "Examens" tab (DESIGN.md rule 12): the published exams the student hasn't been graded on yet.
// Graded ones move to the "Entraînement" tab.
import { useCallback, useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { ChevronRight, ClipboardList } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { EmptyState, ErrorBanner, ListSkeleton, PageHeader } from "../components/page";
import { Pill } from "../components/exam";
import { date, dateTime } from "../lib/exams";
import { plural, serverMessage } from "../lib/format";

const state = (e) => {
    const s = e.mySubmission;
    if (!s) return { tone: "primary", label: "À faire" };
    if (s.status === "SUBMITTED")
        return { tone: "neutral", label: e.resultsAt ? `Envoyé · résultats le ${dateTime(e.resultsAt)}` : "Envoyé · en attente des résultats" };
    return { tone: "warn", label: "En cours · à envoyer" };
};

export default function StudentExams() {
    const [exams, setExams] = useState(null);
    const [error, setError] = useState(null);
    const load = useCallback(() => {
        apiClient.get("/api/v1/exams").then((r) => { setError(null); setExams(r.data); })
            .catch((e) => setError(serverMessage(e, "Les examens n'ont pas pu être chargés.")));
    }, []);
    useEffect(load, [load]);

    const todo = exams?.filter((e) => e.mySubmission?.status !== "GRADED") ?? [];
    const done = exams ? exams.length - todo.length : 0;
    return (
        <Layout active="exams">
            <PageHeader title="Examens" subtitle="Les tests de votre formation. Une fois corrigés, ils passent dans l'onglet Entraînement." />
            <div className="mt-6 space-y-3">
                {error && <ErrorBanner message={error} onRetry={load} />}
                {!exams && !error && <ListSkeleton />}
                {exams && todo.length === 0 && (
                    <EmptyState icon={<ClipboardList className="size-5" />} title="Aucun examen à passer"
                        hint={done ? `Vos ${done} ${plural(done, "examen")} ${plural(done, "corrigé", "corrigés")} vous attendent dans l'onglet Entraînement.`
                            : "Votre formateur n'a pas encore publié de test."} />
                )}
                {todo.map((e) => {
                    const s = state(e);
                    const answered = Object.keys(e.mySubmission?.answers ?? {}).length;
                    return (
                        <Link key={e.id} to={`/examens/${e.id}`}
                            className="flex items-center gap-3 rounded-lg border bg-card p-4 outline-none transition-colors hover:bg-accent focus-visible:ring-2 focus-visible:ring-ring">
                            <div className="min-w-0 flex-1">
                                <p className="truncate font-medium text-foreground">{e.title}</p>
                                <p className="mt-0.5 text-xs text-muted-foreground">
                                    {e.questionCount} {plural(e.questionCount, "question")} · publié le {date(e.publishedAt)}
                                    {e.mySubmission && ` · ${answered}/${e.questionCount} ${plural(answered, "réponse")}`}
                                </p>
                                <div className="mt-2"><Pill tone={s.tone}>{s.label}</Pill></div>
                            </div>
                            <ChevronRight className="size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
                        </Link>
                    );
                })}
            </div>
        </Layout>
    );
}

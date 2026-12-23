// The "Examens" tab (DESIGN.md rule 12): the published exams the student hasn't been graded on yet.
// Graded ones move to the "Entraînement" tab.
import { useCallback, useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { ChevronRight, ClipboardList } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { EmptyState, ErrorBanner, ListSkeleton, PageHeader } from "../components/page";
import { Pill } from "../components/exam";
import DeskTable, { Figure, TwoLines } from "../components/DeskTable";
import { DESK, useMinWidth } from "../useMinWidth";
import { date, dateTime } from "../lib/exams";
import { plural, serverMessage } from "../lib/format";

const state = (e) => {
    const s = e.mySubmission;
    if (!s) return { tone: "primary", label: "À faire" };
    if (s.status === "SUBMITTED")
        return { tone: "neutral", label: e.resultsAt ? `Envoyé · résultats le ${dateTime(e.resultsAt)}` : "Envoyé · en attente des résultats" };
    return { tone: "warn", label: "En cours · à envoyer" };
};

const answeredOf = (e) => Object.keys(e.mySubmission?.answers ?? {}).length;

const COLUMNS = [
    { key: "title", label: "Examen", width: "minmax(0,2fr)", cell: (e) => <TwoLines strong main={e.title} sub={`Publié le ${date(e.publishedAt)}`} /> },
    { key: "state", label: "État", width: "minmax(0,1.4fr)", cell: (e) => <Pill tone={state(e).tone}>{state(e).label}</Pill> },
    { key: "answers", label: "Réponses", width: "7rem", end: true, cell: (e) => <Figure>{e.mySubmission ? `${answeredOf(e)}/${e.questionCount}` : "—"}</Figure> },
    { key: "questions", label: "Questions", width: "6.5rem", end: true, cell: (e) => <Figure>{e.questionCount}</Figure> },
];

export default function StudentExams() {
    const desk = useMinWidth(DESK);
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
            <PageHeader page="exams" title="Examens" subtitle="Les tests à passer ; une fois corrigés, ils sont dans Entraînement." />
            <div className="mt-6 space-y-3">
                {error && <ErrorBanner message={error} onRetry={load} />}
                {!exams && !error && <ListSkeleton />}
                {exams && todo.length === 0 && (
                    <EmptyState icon={<ClipboardList className="size-5" />} title="Aucun examen à passer"
                        hint={done ? `Vos ${done} ${plural(done, "examen")} ${plural(done, "corrigé", "corrigés")} vous attendent dans Entraînement.`
                            : "Votre formateur n'a pas encore publié de test."} />
                )}
                {desk && todo.length > 0 && <DeskTable label="Examens" columns={COLUMNS} rows={todo} keyOf={(e) => e.id} to={(e) => `/examens/${e.id}`} />}
                {!desk && todo.map((e) => {
                    const s = state(e);
                    const answered = answeredOf(e);
                    return (
                        <Link key={e.id} to={`/examens/${e.id}`}
                            className="flex items-center gap-3 rounded-lg border bg-card p-4 outline-none transition-colors hover:bg-accent focus-visible:ring-2 focus-visible:ring-ring">
                            <div className="min-w-0 flex-1">
                                <p className="[overflow-wrap:anywhere] font-medium text-foreground">{e.title}</p>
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

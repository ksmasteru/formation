// Answering an exam (DESIGN.md rules 2, 4, 5; §4.3): the official submission (/examens/:id) or a
// practice attempt (/entrainement/:examId/:attemptId). One card per question, every change autosaved,
// a sticky progress bar, a question navigator, the original PDF one tap away, and "Me corriger"
// once the key is published. A graded attempt opens its report.
import { useCallback, useEffect, useMemo, useState } from "react";
import { Navigate, useNavigate, useParams } from "react-router-dom";
import { CircleCheck, Grid3x3, LoaderCircle, TriangleAlert } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { ErrorBanner, ListSkeleton } from "../components/page";
import { Button } from "@/components/ui/button";
import { Sheet, SheetContent, SheetHeader, SheetTitle } from "@/components/ui/sheet";
import { PdfButton, QuestionCard } from "../components/exam";
import { useAutosave } from "../lib/exams";
import { plural, serverMessage } from "../lib/format";

export default function AttemptPage({ practice = false }) {
    const params = useParams();
    const examId = practice ? params.examId : params.id;
    const attemptId = params.attemptId;
    const navigate = useNavigate();
    const [exam, setExam] = useState(null);
    const [answers, setAnswers] = useState(null);
    const [graded, setGraded] = useState(false);
    const [error, setError] = useState(null);
    const [grading, setGrading] = useState(false);
    const [navOpen, setNavOpen] = useState(false);

    const reportPath = practice ? `/entrainement/${examId}/${attemptId}/rapport` : `/examens/${examId}/rapport`;

    const load = useCallback(() => Promise.all([
        apiClient.get(`/api/v1/exams/${examId}`),
        practice
            ? apiClient.get(`/api/v1/exams/${examId}/practice`).then((r) => r.data.find((a) => a.id === attemptId))
            : apiClient.get(`/api/v1/exams/${examId}/submission`).then((r) => r.data).catch((err) => {
                if (err.response?.status === 404) return null;
                throw err;
            }),
    ]).then(([{ data: e }, attempt]) => {
        if (practice && !attempt) throw new Error("Cet entraînement n'existe pas.");
        setError(null);
        setExam(e);
        setAnswers(attempt?.answers ?? {});
        setGraded(attempt?.status === "GRADED");
    }).catch((err) => setError(serverMessage(err, err.message || "L'examen n'a pas pu être chargé."))), [examId, attemptId, practice]);
    useEffect(() => { load(); }, [load]);

    const savePath = practice ? `/api/v1/practice/${attemptId}/answers` : `/api/v1/exams/${examId}/submission/answers`;
    const save = useCallback((map) => apiClient.put(savePath, { answers: map }), [savePath]);
    const autosave = useAutosave(save);

    const change = (no, letters) => {
        const next = { ...answers };
        if (letters) next[no] = letters; else delete next[no];
        setAnswers(next);
        autosave.schedule(next);
    };

    const answered = useMemo(() => Object.keys(answers ?? {}).length, [answers]);
    const total = exam?.questions.length ?? 0;

    const grade = async () => {
        setGrading(true);
        try {
            await autosave.saveNow();
            await apiClient.post(practice ? `/api/v1/practice/${attemptId}/grade` : `/api/v1/exams/${examId}/submission/grade`);
            navigate(reportPath, { replace: true });
        } catch (err) {
            setError(serverMessage(err, "La correction n'a pas pu être faite."));
            setGrading(false);
        }
    };

    if (graded) return <Navigate to={reportPath} replace />;
    const blank = total - answered;
    return (
        <Layout active={practice ? "practice" : "exams"}>
            {error && <ErrorBanner message={error} onRetry={load} />}
            {!exam && !error && <ListSkeleton />}
            {exam && answers && (
                <>
                    <header>
                        <p className="text-xs font-medium uppercase tracking-wide text-primary">{practice ? "Entraînement" : "Examen"}</p>
                        <h1 className="mt-1 text-xl font-semibold tracking-tight text-foreground">{exam.title}</h1>
                        <p className="mt-1 text-sm text-muted-foreground">
                            Plusieurs réponses possibles par question. Vos réponses s'enregistrent toutes seules.
                        </p>
                        <div className="mt-3"><PdfButton path={`/api/v1/exams/${examId}/test-pdf`} title={exam.title} /></div>
                    </header>

                    {/* sticky progress */}
                    <div className="sticky top-14 z-10 -mx-4 mt-4 border-b bg-background/95 px-4 py-2 backdrop-blur max-sm:top-0">
                        <div className="flex items-center justify-between gap-3 text-sm">
                            <span className="font-medium text-foreground">{answered}/{total} {plural(answered, "répondue")}</span>
                            <span className="flex items-center gap-3">
                                <SaveState state={autosave.state} />
                                <Button variant="ghost" size="sm" onClick={() => setNavOpen(true)}><Grid3x3 aria-hidden="true" />Questions</Button>
                            </span>
                        </div>
                        <div className="mt-1.5 h-1.5 overflow-hidden rounded-full bg-foreground/[0.07]">
                            <div className="h-full rounded-full bg-primary transition-[width]" style={{ width: `${total ? (100 * answered) / total : 0}%` }} />
                        </div>
                    </div>

                    <div className="mt-4 space-y-4">
                        {exam.questions.map((q) => (
                            <QuestionCard key={q.no} id={`q${q.no}`} question={q} value={answers[q.no] ?? ""}
                                onChange={(letters) => change(String(q.no), letters)} />
                        ))}
                    </div>

                    <section className="mt-6 rounded-lg border bg-card p-4">
                        {exam.keyPublished ? (
                            <>
                                <p className="text-sm text-foreground">
                                    {blank > 0 ? `${blank} ${plural(blank, "question")} sans réponse : elles compteront fausses.` : "Toutes les questions ont une réponse."}
                                </p>
                                <p className="mt-1 text-sm text-muted-foreground">
                                    {practice ? "La note s'affiche avec le détail de vos erreurs." : "Après la correction, vos réponses ne pourront plus changer : cette note est votre note officielle."}
                                </p>
                                <Button className="mt-3 w-full sm:w-auto" onClick={grade} disabled={grading}>
                                    {grading ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <CircleCheck aria-hidden="true" />}
                                    Me corriger
                                </Button>
                            </>
                        ) : (
                            <p className="flex items-start gap-2 text-sm text-muted-foreground">
                                <TriangleAlert className="mt-0.5 size-4 shrink-0 text-warn" aria-hidden="true" />
                                Le corrigé n'est pas encore publié par votre formateur. Vos réponses sont enregistrées : revenez pour « Me corriger » dès qu'il le sera.
                            </p>
                        )}
                    </section>

                    <Sheet open={navOpen} onOpenChange={setNavOpen}>
                        <SheetContent side="bottom" className="max-h-[70vh]">
                            <SheetHeader><SheetTitle>Aller à une question</SheetTitle></SheetHeader>
                            <div className="grid grid-cols-6 gap-2 overflow-y-auto px-4 pb-6 sm:grid-cols-10">
                                {exam.questions.map((q) => (
                                    <a key={q.no} href={`#q${q.no}`} onClick={() => setNavOpen(false)}
                                        className={`flex h-10 items-center justify-center rounded-md border font-data text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring ${
                                            answers[q.no] ? "border-primary bg-primary text-primary-foreground" : "text-foreground hover:bg-accent"}`}>
                                        {q.no}
                                    </a>
                                ))}
                            </div>
                        </SheetContent>
                    </Sheet>
                </>
            )}
        </Layout>
    );
}

function SaveState({ state }) {
    if (state === "saving") return <span className="text-xs text-muted-foreground">Enregistrement…</span>;
    if (state === "saved") return <span className="text-xs text-ok">Enregistré</span>;
    if (state === "error") return <span className="text-xs text-crit">Non enregistré : vérifiez la connexion</span>;
    return null;
}

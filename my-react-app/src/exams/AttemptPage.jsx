// Answering an exam (DESIGN.md rules 2, 4, 5; §4.3): the official submission (/examens/:id) or a
// practice attempt (/entrainement/:examId/:attemptId). One card per question, every change autosaved,
// a sticky progress bar and a question navigator; on a computer they stay beside the questions, with the
// end of the exam (DESIGN D-76). At the end of the exam, "Envoyer mes réponses"
// (D-57): the copy is frozen, the trainer sees it, and it is graded with the key (at once if it is
// published). A practice attempt ends with "Me corriger". In both, once the key is published, each
// question can be corrected on its own ("Corriger", D-69: its answer shown, the question then locked
// by the server). No PDF: students answer in the app (D-51). A graded attempt opens its report.
import { useCallback, useEffect, useMemo, useState } from "react";
import { Navigate, useNavigate, useParams } from "react-router-dom";
import { CircleCheck, Eye, Grid3x3, LoaderCircle, Send, TriangleAlert } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { Button } from "@/components/ui/button";
import { Sheet, SheetContent, SheetHeader, SheetTitle } from "@/components/ui/sheet";
import { ErrorBanner, ListSkeleton, PageHeader } from "../components/page";
import { QuestionCard } from "../components/exam";
import { DESK, useMinWidth } from "../useMinWidth";
import { dateTime, useAutosave } from "../lib/exams";
import { plural, serverMessage } from "../lib/format";

export default function AttemptPage({ practice = false }) {
    const params = useParams();
    const examId = practice ? params.examId : params.id;
    const attemptId = params.attemptId;
    const navigate = useNavigate();
    const desk = useMinWidth(DESK);
    const [exam, setExam] = useState(null);
    const [answers, setAnswers] = useState(null);
    const [graded, setGraded] = useState(false);
    // a practice attempt on my mistakes (D-68): its question numbers, null = the whole exam
    const [questionNos, setQuestionNos] = useState(null);
    // a submission sent and waiting for the key: shown read-only
    const [sentAt, setSentAt] = useState(null);
    const [error, setError] = useState(null);
    const [grading, setGrading] = useState(false);
    const [navOpen, setNavOpen] = useState(false);
    // "Corriger" (D-69): the questions corrected one by one, { no: { correct, cancelled } } (the server
    // keeps them, and their answers); checking: the question being corrected
    const [corrections, setCorrections] = useState({});
    const [checking, setChecking] = useState(null);
    const base = practice ? `/api/v1/practice/${attemptId}` : `/api/v1/exams/${examId}/submission`;

    const reportPath = practice ? `/entrainement/${examId}/${attemptId}/rapport` : `/examens/${examId}/rapport`;

    const load = useCallback(() => Promise.all([
        apiClient.get(`/api/v1/exams/${examId}`),
        practice
            ? apiClient.get(`/api/v1/exams/${examId}/practice`).then((r) => r.data.find((a) => a.id === attemptId))
            : apiClient.get(`/api/v1/exams/${examId}/submission`).then((r) => r.data).catch((err) => {
                if (err.response?.status === 404) return null;
                throw err;
            }),
    ]).then(async ([{ data: e }, attempt]) => {
        if (practice && !attempt) throw new Error("Cet entraînement n'existe pas.");
        const corrected = attempt?.correctedNos?.length && attempt.status === "IN_PROGRESS"
            ? (await apiClient.get(`${base}/corrections`)).data : [];
        setCorrections(Object.fromEntries(corrected.map((c) => [c.no, c])));
        setError(null);
        setExam(e);
        setAnswers(attempt?.answers ?? {});
        setGraded(attempt?.status === "GRADED");
        setQuestionNos(attempt?.questionNos ?? null);
        setSentAt(attempt?.status === "SUBMITTED" ? attempt.submittedAt : null);
    }).catch((err) => setError(serverMessage(err, err.message || "L'examen n'a pas pu être chargé."))), [examId, attemptId, practice, base]);
    useEffect(() => { load(); }, [load]);

    const savePath = practice ? `/api/v1/practice/${attemptId}/answers` : `/api/v1/exams/${examId}/submission/answers`;
    const save = useCallback((map) => apiClient.put(savePath, { answers: map }), [savePath]);
    const autosave = useAutosave(save);

    const change = (no, letters) => {
        if (sentAt || locked(corrections[no])) return;
        const next = { ...answers };
        if (letters) next[no] = letters; else delete next[no];
        setAnswers(next);
        autosave.schedule(next);
    };

    const questions = useMemo(() => {
        if (!exam) return [];
        return questionNos ? exam.questions.filter((q) => questionNos.includes(q.no)) : exam.questions;
    }, [exam, questionNos]);
    const answered = useMemo(() => Object.keys(answers ?? {}).length, [answers]);
    const total = questions.length;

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

    // "Corriger": the key of this one question; a corrected question can no longer change. Its answer
    // is saved first, so the server locks what is on the screen
    const correctOne = async (no) => {
        setChecking(no);
        try {
            await autosave.saveNow();
            const { data } = await apiClient.post(`${base}/questions/${no}/correction`);
            setCorrections((prev) => ({ ...prev, [no]: data }));
        } catch (err) {
            setError(serverMessage(err, "La correction de cette question n'a pas pu être faite."));
        } finally {
            setChecking(null);
        }
    };

    const blank = total - answered;
    // "Envoyer mes réponses": the last answers saved first; graded at once if the key is out
    const send = async () => {
        const gap = blank > 0 ? `\n\n${blank} ${plural(blank, "question")} sans réponse : elles compteront fausses.` : "";
        if (!window.confirm(`Envoyer vos réponses ? Vous ne pourrez plus les modifier, et votre formateur les verra.${gap}`)) return;
        setGrading(true);
        try {
            await autosave.saveNow();
            const { data } = await apiClient.post(`/api/v1/exams/${examId}/submission/submit`);
            if (data.status === "GRADED") navigate(reportPath, { replace: true });
            else { setSentAt(data.submittedAt); setGrading(false); window.scrollTo({ top: 0 }); }
        } catch (err) {
            setError(serverMessage(err, "Vos réponses n'ont pas pu être envoyées. Vérifiez votre connexion et réessayez."));
            setGrading(false);
        }
    };

    if (graded) return <Navigate to={reportPath} replace />;

    const title = `${practice ? "Entraînement" : "Examen"}${questionNos ? " sur vos erreurs" : ""}`;
    const progress = (
        <div className="h-1.5 overflow-hidden rounded-full bg-foreground/[0.07]">
            <div className="h-full rounded-full bg-primary transition-[width]" style={{ width: `${total ? (100 * answered) / total : 0}%` }} />
        </div>
    );
    const count = <span className="font-medium text-foreground">{answered}/{total} {plural(answered, "répondue")}</span>;
    // every question's number, filled once it is answered: a click goes to it
    const numbers = (className) => (
        <div className={`grid gap-2 ${className}`}>
            {questions.map((q) => (
                <a key={q.no} href={`#q${q.no}`} onClick={() => setNavOpen(false)} aria-label={`Question ${q.no}${answers[q.no] ? ", répondue" : ""}`}
                    className={`flex h-10 items-center justify-center rounded-md border font-data text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring ${
                        answers[q.no] ? "border-primary bg-primary text-primary-foreground" : "text-foreground hover:bg-accent"}`}>
                    {q.no}
                </a>
            ))}
        </div>
    );
    // the end: the official submission is sent, a practice attempt corrected
    const finish = sentAt ? null : !practice ? (
        <section className="rounded-lg border bg-card p-4">
            <h2 className="font-semibold text-foreground">Fin de l'examen</h2>
            <p className="mt-1 text-sm text-foreground">
                {answered}/{total} {plural(answered, "réponse")}
                {blank > 0 ? ` · ${blank} ${plural(blank, "question")} sans réponse : elles compteront fausses.` : " · toutes les questions ont une réponse."}
            </p>
            <p className="mt-1 text-sm text-muted-foreground">
                Une fois envoyées, vos réponses ne pourront plus changer et votre formateur les verra. Cette note sera votre note officielle.
            </p>
            <Button className="mt-3 w-full sm:w-auto xl:w-full" onClick={send} disabled={grading}>
                {grading ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Send aria-hidden="true" />}
                Envoyer mes réponses
            </Button>
        </section>
    ) : (
        <section className="rounded-lg border bg-card p-4">
            {exam?.keyPublished ? (
                <>
                    <p className="text-sm text-foreground">
                        {blank > 0 ? `${blank} ${plural(blank, "question")} sans réponse : elles compteront fausses.` : "Toutes les questions ont une réponse."}
                    </p>
                    <p className="mt-1 text-sm text-muted-foreground">La note s'affiche avec le détail de vos erreurs.</p>
                    <Button className="mt-3 w-full sm:w-auto xl:w-full" onClick={grade} disabled={grading}>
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
    );

    return (
        <Layout active={practice ? "practice" : "exams"}>
            {error && <div className="mb-4"><ErrorBanner message={error} onRetry={load} /></div>}
            {!exam && !error && <ListSkeleton />}
            {exam && answers && (
                <>
                    <PageHeader page={practice ? "practice" : "exams"} title={exam.title}
                        subtitle={`${title} : plusieurs réponses possibles par question, enregistrées toutes seules${practice || sentAt ? "." : " ; envoyez-les à la fin."}`} />
                    {questionNos && (
                        <p className="mt-2 text-sm text-foreground">
                            Seulement les {total} {plural(total, "question")} que vous aviez {total > 1 ? "manquées" : "manquée"} à votre dernière correction.
                        </p>
                    )}
                    {sentAt && (
                        <p className="mt-3 flex max-w-4xl items-start gap-2 rounded-md border border-ok/30 bg-ok/10 px-3 py-2 text-sm text-foreground">
                            <CircleCheck className="mt-0.5 size-4 shrink-0 text-ok" aria-hidden="true" />
                            <span>
                                Copie envoyée le {dateTime(sentAt)}. Votre formateur la voit ; votre note et les bonnes réponses
                                s'afficheront ici {exam.resultsAt ? `le ${dateTime(exam.resultsAt)}` : "à la publication des résultats"}.
                            </span>
                        </p>
                    )}

                    {/* under the header (4rem) while the questions go by */}
                    {!desk && (
                        <div className="sticky top-16 z-10 -mx-4 mt-4 border-b bg-background/95 px-4 py-2 backdrop-blur sm:-mx-6 sm:px-6">
                            <div className="mb-1.5 flex items-center justify-between gap-3 text-sm">
                                {count}
                                <span className="flex items-center gap-3">
                                    {!sentAt && <SaveState state={autosave.state} />}
                                    <Button variant="ghost" size="sm" onClick={() => setNavOpen(true)}><Grid3x3 aria-hidden="true" />Questions</Button>
                                </span>
                            </div>
                            {progress}
                        </div>
                    )}

                    <div className="mt-4 xl:mt-6 xl:grid xl:grid-cols-[minmax(0,56rem)_22rem] xl:items-start xl:gap-8">
                        <div className="min-w-0 space-y-4">
                            {questions.map((q) => {
                                const value = answers[q.no] ?? "";
                                const c = corrections[q.no];
                                if (locked(c))
                                    return <QuestionCard key={q.no} id={`q${q.no}`} mode="report" question={q} value={value}
                                        correct={c.correct ?? ""} cancelled={c.cancelled} outcome={outcomeOf(value, c)} />;
                                const action = sentAt || !exam.keyPublished ? null : c ? (
                                    <span className="text-xs text-muted-foreground">Pas de réponse au corrigé</span>
                                ) : (
                                    <Button variant="outline" size="xs" onClick={() => correctOne(q.no)} disabled={checking === q.no}
                                        aria-label={`Corriger la question ${q.no}`}>
                                        {checking === q.no ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Eye aria-hidden="true" />}
                                        Corriger
                                    </Button>
                                );
                                return <QuestionCard key={q.no} id={`q${q.no}`} question={q} value={value} disabled={Boolean(sentAt)}
                                    onChange={(letters) => change(String(q.no), letters)} action={action} />;
                            })}
                        </div>
                        {/* a computer keeps where they are and what is left to do beside the questions */}
                        {desk ? (
                            <aside className="sticky top-20 max-h-[calc(100vh-6rem)] space-y-4 overflow-y-auto">
                                <section className="rounded-lg border bg-card p-4" aria-label="Questions">
                                    <div className="mb-2 flex items-center justify-between gap-3 text-sm">{count}{!sentAt && <SaveState state={autosave.state} />}</div>
                                    {progress}
                                    {numbers("mt-4 grid-cols-6")}
                                </section>
                                {finish}
                            </aside>
                        ) : finish && <div className="mt-6">{finish}</div>}
                    </div>

                    <Sheet open={navOpen && !desk} onOpenChange={setNavOpen}>
                        <SheetContent side="bottom" className="max-h-[70vh] font-ui">
                            <SheetHeader><SheetTitle>Aller à une question</SheetTitle></SheetHeader>
                            {numbers("grid-cols-6 overflow-y-auto px-4 pb-6 sm:grid-cols-10")}
                        </SheetContent>
                    </Sheet>
                </>
            )}
        </Layout>
    );
}

// a corrected question with an answer in the key (or cancelled): shown corrected, no longer changes
const locked = (c) => Boolean(c && (c.correct != null || c.cancelled));

// as the report grades it (rule 6): all or nothing, blank, or cancelled
function outcomeOf(given, { correct, cancelled }) {
    if (cancelled) return "CANCELLED";
    if (!given) return "BLANK";
    return given.split("").sort().join("") === correct ? "RIGHT" : "WRONG";
}

function SaveState({ state }) {
    if (state === "saving") return <span className="text-xs text-muted-foreground">Enregistrement…</span>;
    if (state === "saved") return <span className="text-xs text-ok">Enregistré</span>;
    if (state === "error") return <span className="text-xs text-crit">Non enregistré : vérifiez la connexion</span>;
    return null;
}

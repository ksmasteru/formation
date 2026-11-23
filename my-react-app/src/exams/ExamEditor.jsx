// One test for the trainer (DESIGN.md §4.2, §4.4, rules 3, 7, 10): the questions read from the PDF,
// checked and edited next to the original, then "Publier le test"; the answer PDF, whose yellow
// highlights fill a draft key, checked on the same cards, then "Publier le corrigé".
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import {
    ArrowDown, ArrowLeft, ArrowUp, Ban, ChartColumn, FileUp, LoaderCircle, Lock, Plus, RotateCw, Save, Send, Trash2, TriangleAlert, X,
} from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { ErrorBanner, ListSkeleton, Notice } from "../components/page";
import { Button } from "@/components/ui/button";
import { Pill, PdfButton, PdfPages, QuestionCard } from "../components/exam";
import { STATUS_LABEL, STATUS_TONE, letter } from "../lib/exams";
import { plural, serverMessage } from "../lib/format";

let uid = 0;
const toDraft = (questions) => questions.map((q) => ({
    uid: ++uid, from: q.no, sourceNo: q.sourceNo, context: q.context ?? "", stem: q.stem, options: [...q.options], topic: q.topic ?? "",
}));
const field = "w-full rounded-md border bg-background px-3 py-2 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-60";

export default function ExamEditor() {
    const { id } = useParams();
    const navigate = useNavigate();
    const [exam, setExam] = useState(null);
    const [key, setKey] = useState(null);
    const [draft, setDraft] = useState([]);
    const [dirty, setDirty] = useState(false);
    const [keyDraft, setKeyDraft] = useState({});
    const [keyDirty, setKeyDirty] = useState(false);
    const [tab, setTab] = useState("questions");
    const [error, setError] = useState(null);
    const [notice, setNotice] = useState(null);
    const [busy, setBusy] = useState(null);
    const [answerPdfResult, setAnswerPdfResult] = useState(null);
    const testPdfInput = useRef(null);
    const answerPdfInput = useRef(null);

    const applyExam = useCallback((e) => {
        setExam(e);
        setDraft(toDraft(e.questions));
        setDirty(false);
    }, []);
    const applyKey = useCallback((k) => {
        setKey(k);
        setKeyDraft(Object.fromEntries(k.rows.map((r) => [r.questionNo, { letters: r.correctOptions, cancelled: r.cancelled }])));
        setKeyDirty(false);
    }, []);

    const load = useCallback(() => Promise.all([apiClient.get(`/api/v1/exams/${id}`), apiClient.get(`/api/v1/exams/${id}/key`)])
        .then(([e, k]) => {
            setError(null);
            applyExam(e.data);
            applyKey(k.data);
        })
        .catch((err) => setError(serverMessage(err, "Le test n'a pas pu être chargé."))), [id, applyExam, applyKey]);
    useEffect(() => { load(); }, [load]);

    // while the questions are being read
    useEffect(() => {
        if (exam?.status !== "EXTRACTING") return undefined;
        const t = setInterval(load, 3000);
        return () => clearInterval(t);
    }, [exam?.status, load]);

    const run = async (name, fn, done) => {
        setBusy(name);
        setError(null);
        setNotice(null);
        try {
            await fn();
            if (done) setNotice(done);
        } catch (err) {
            setError(serverMessage(err, "L'action n'a pas abouti."));
        } finally {
            setBusy(null);
        }
    };

    const topics = useMemo(() => [...new Set(draft.map((q) => q.topic.trim()).filter(Boolean))].sort(), [draft]);
    if (!exam) return <Layout active="tests" wide>{error ? <ErrorBanner message={error} onRetry={load} /> : <ListSkeleton />}</Layout>;

    const published = exam.status === "PUBLISHED";
    const structureLocked = exam.locked || exam.keyPublished;
    const edit = (i, patch) => { setDraft((d) => d.map((q, j) => (j === i ? { ...q, ...patch } : q))); setDirty(true); };
    const move = (i, by) => { setDraft((d) => { const n = [...d]; [n[i], n[i + by]] = [n[i + by], n[i]]; return n; }); setDirty(true); };
    const remove = (i) => { setDraft((d) => d.filter((_, j) => j !== i)); setDirty(true); };
    const insert = (i) => {
        setDraft((d) => [...d.slice(0, i), { uid: ++uid, from: null, sourceNo: null, context: "", stem: "", options: ["", ""], topic: "" }, ...d.slice(i)]);
        setDirty(true);
    };

    const saveQuestions = () => run("questions", async () => {
        const { data } = await apiClient.put(`/api/v1/exams/${id}/questions`, {
            questions: draft.map((q) => ({ from: q.from, sourceNo: q.sourceNo, context: q.context || null, stem: q.stem, options: q.options, topic: q.topic || null })),
        });
        applyExam(data);
        applyKey((await apiClient.get(`/api/v1/exams/${id}/key`)).data);
    }, "Questions enregistrées.");

    const publish = () => {
        if (dirty) return setError("Enregistrez d'abord vos modifications.");
        if (!window.confirm("Publier le test ? Les étudiants le verront et pourront répondre. La publication est définitive.")) return undefined;
        return run("publish", async () => applyExam((await apiClient.post(`/api/v1/exams/${id}/publish`)).data), "Le test est publié.");
    };
    const rerun = () => {
        if (!window.confirm("Relire le PDF ? Les questions et le corrigé actuels seront remplacés.")) return;
        run("rerun", async () => applyExam((await apiClient.post(`/api/v1/exams/${id}/extraction`)).data));
    };
    const destroy = () => {
        if (!window.confirm(`Supprimer « ${exam.title} » avec ses questions, son corrigé et ses PDF ?`)) return;
        run("delete", async () => { await apiClient.delete(`/api/v1/exams/${id}`); navigate("/tests", { replace: true }); });
    };
    const upload = (path, file, after) => {
        const form = new FormData();
        form.append("file", file);
        return apiClient.put(`/api/v1/exams/${id}/${path}`, form).then((r) => after(r.data));
    };
    const replaceTestPdf = (file) => run("testpdf", () => upload("test-pdf", file, applyExam), "Nouveau PDF déposé : ses questions sont en cours de lecture.");
    const uploadAnswerPdf = (file) => run("answerpdf", () => upload("answer-pdf", file, async (r) => {
        setAnswerPdfResult(r);
        applyExam(r.exam);
        applyKey((await apiClient.get(`/api/v1/exams/${id}/key`)).data);
    }));

    const setRow = (no, patch) => {
        setKeyDraft((k) => ({ ...k, [no]: { letters: "", cancelled: false, ...k[no], ...patch } }));
        setKeyDirty(true);
    };
    const saveKey = () => {
        if (key.published && !window.confirm("Le corrigé est publié : tous les étudiants déjà corrigés seront recorrigés. Continuer ?")) return;
        run("key", async () => {
            const rows = Object.entries(keyDraft).filter(([, r]) => r.letters || r.cancelled)
                .map(([no, r]) => ({ questionNo: Number(no), correctOptions: r.letters, cancelled: r.cancelled }));
            applyKey((await apiClient.put(`/api/v1/exams/${id}/key`, { rows })).data);
        }, key.published ? "Corrigé enregistré : les notes ont été recalculées." : "Corrigé enregistré.");
    };
    const publishKey = () => {
        if (keyDirty) return setError("Enregistrez d'abord le corrigé.");
        if (!window.confirm("Publier le corrigé ? Les étudiants pourront se faire corriger. C'est définitif (le corrigé reste modifiable).")) return undefined;
        return run("publishKey", async () => { applyKey((await apiClient.post(`/api/v1/exams/${id}/key/publish`)).data); await load(); },
            "Corrigé publié : les étudiants peuvent se faire corriger.");
    };
    const missingKey = exam.questions.filter((q) => !keyDraft[q.no]?.letters && !keyDraft[q.no]?.cancelled).length;

    return (
        <Layout active="tests" full>
            <Link to="/tests" className="inline-flex items-center gap-1 text-sm text-muted-foreground hover:text-foreground"><ArrowLeft className="size-4" aria-hidden="true" />Tests</Link>
            <header className="mt-3 flex flex-wrap items-start justify-between gap-3">
                <div>
                    <h1 className="text-xl font-semibold tracking-tight text-foreground">{exam.title}</h1>
                    <div className="mt-2 flex flex-wrap gap-2">
                        <Pill tone={STATUS_TONE[exam.status]}>{exam.status === "EXTRACTING" && <LoaderCircle className="size-3 animate-spin" aria-hidden="true" />}{STATUS_LABEL[exam.status]}</Pill>
                        <Pill tone={key?.published ? "ok" : "neutral"}>{key?.published ? "Corrigé publié" : "Corrigé non publié"}</Pill>
                        {exam.locked && <Pill tone="neutral"><Lock className="size-3" aria-hidden="true" />Questions verrouillées</Pill>}
                    </div>
                </div>
                <div className="flex flex-wrap gap-2">
                    {published && <Button asChild variant="outline" size="sm"><Link to={`/tests/${id}/resultats`}><ChartColumn aria-hidden="true" />Résultats</Link></Button>}
                    {!published && exam.status !== "EXTRACTING" && (
                        <Button variant="outline" size="sm" onClick={rerun} disabled={busy != null}><RotateCw aria-hidden="true" />Relire le PDF</Button>
                    )}
                    {!published && (
                        <>
                            <input ref={testPdfInput} type="file" accept="application/pdf" className="sr-only"
                                onChange={(e) => { const f = e.target.files?.[0]; e.target.value = ""; if (f) replaceTestPdf(f); }} />
                            <Button variant="outline" size="sm" onClick={() => testPdfInput.current?.click()} disabled={busy != null}><FileUp aria-hidden="true" />Autre PDF</Button>
                            <Button variant="outline" size="sm" onClick={destroy} disabled={busy != null}><Trash2 aria-hidden="true" />Supprimer</Button>
                        </>
                    )}
                    {exam.status === "DRAFT" && (
                        <Button size="sm" onClick={publish} disabled={busy != null || exam.questions.length === 0}>
                            {busy === "publish" ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Send aria-hidden="true" />}Publier le test
                        </Button>
                    )}
                </div>
            </header>

            <div className="mt-4 space-y-2">
                {error && <ErrorBanner message={error} />}
                {notice && <Notice>{notice}</Notice>}
                {exam.status === "EXTRACTING" && (
                    <p className="flex items-center gap-2 rounded-md border bg-card px-3 py-2 text-sm text-muted-foreground">
                        <LoaderCircle className="size-4 animate-spin" aria-hidden="true" />Lecture des questions du PDF… (une minute au plus)
                    </p>
                )}
                {exam.status === "EXTRACTION_FAILED" && (
                    <ErrorBanner message={`${exam.extractionError} Vous pouvez relire le PDF, en déposer un autre, ou saisir les questions à la main ci-dessous.`} />
                )}
                {exam.warnings.length > 0 && tab === "questions" && <Warnings items={exam.warnings} />}
            </div>

            <div className="mt-5 inline-flex rounded-md border p-0.5 text-sm" role="tablist">
                {[["questions", `Questions (${exam.questions.length})`], ["key", "Corrigé"]].map(([t, label]) => (
                    <button key={t} type="button" role="tab" aria-selected={tab === t} onClick={() => setTab(t)}
                        className={`rounded px-3 py-1.5 outline-none focus-visible:ring-2 focus-visible:ring-ring ${tab === t ? "bg-primary text-primary-foreground" : "text-muted-foreground hover:text-foreground"}`}>
                        {label}
                    </button>
                ))}
            </div>

            <div className="mt-4 grid gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(0,0.85fr)]">
                <div className="min-w-0 space-y-4">
                    {tab === "questions" && (
                        <>
                            {exam.locked && <p className="flex items-center gap-2 text-sm text-muted-foreground"><Lock className="size-4" aria-hidden="true" />Des étudiants ont commencé : les questions ne changent plus. Une question fausse s'annule dans le corrigé.</p>}
                            {!exam.locked && exam.keyPublished && <p className="text-sm text-muted-foreground">Le corrigé est publié : seul le texte des questions peut encore être corrigé.</p>}
                            <datalist id="topics">{topics.map((t) => <option key={t} value={t} />)}</datalist>
                            {draft.map((q, i) => (
                                <QuestionEditor key={q.uid} q={q} i={i} count={draft.length} locked={exam.locked} structureLocked={structureLocked}
                                    edit={edit} move={move} remove={remove} insert={insert} />
                            ))}
                            {!structureLocked && exam.status !== "EXTRACTING" && (
                                <Button variant="outline" onClick={() => insert(draft.length)}><Plus aria-hidden="true" />Ajouter une question</Button>
                            )}
                            {!exam.locked && exam.status !== "EXTRACTING" && (
                                <div className="sticky bottom-3 z-10 flex justify-end">
                                    <Button onClick={saveQuestions} disabled={!dirty || busy != null} className="shadow-md">
                                        {busy === "questions" ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Save aria-hidden="true" />}
                                        Enregistrer les questions
                                    </Button>
                                </div>
                            )}
                        </>
                    )}
                    {tab === "key" && key && (
                        <>
                            <section className="rounded-lg border bg-card p-4">
                                <h2 className="text-sm font-semibold text-foreground">PDF du corrigé</h2>
                                <p className="mt-1 text-sm text-muted-foreground">
                                    Le même sujet avec les bonnes réponses surlignées en jaune : l'application coche ces réponses pour vous. Vérifiez-les avant de publier.
                                    Les étudiants l'ouvrent une fois leur copie corrigée.
                                </p>
                                <input ref={answerPdfInput} type="file" accept="application/pdf" className="sr-only"
                                    onChange={(e) => { const f = e.target.files?.[0]; e.target.value = ""; if (f) uploadAnswerPdf(f); }} />
                                <div className="mt-3 flex flex-wrap gap-2">
                                    <Button variant="outline" size="sm" onClick={() => answerPdfInput.current?.click()} disabled={busy != null}>
                                        {busy === "answerpdf" ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <FileUp aria-hidden="true" />}
                                        {exam.hasAnswerPdf ? "Remplacer le PDF du corrigé" : "Déposer le PDF du corrigé"}
                                    </Button>
                                    {exam.hasAnswerPdf && <PdfButton path={`/api/v1/exams/${id}/answer-pdf`} title="PDF du corrigé" label="Voir" />}
                                </div>
                                {answerPdfResult && (
                                    <div className="mt-3 text-sm">
                                        <p className="text-foreground">{answerPdfResult.keyFilled} {plural(answerPdfResult.keyFilled, "question remplie", "questions remplies")} depuis les surlignages.</p>
                                        {answerPdfResult.warnings.length > 0 && <Warnings items={answerPdfResult.warnings} />}
                                    </div>
                                )}
                            </section>
                            <p className="text-sm text-muted-foreground">
                                {missingKey > 0 ? `${missingKey} ${plural(missingKey, "question")} sans réponse dans le corrigé.` : "Chaque question a sa réponse."}
                                {" "}Plusieurs bonnes réponses possibles ; une question annulée ne compte pas dans la note.
                            </p>
                            {exam.questions.map((q) => {
                                const row = keyDraft[q.no] ?? { letters: "", cancelled: false };
                                return (
                                    <div key={q.no} className="space-y-2">
                                        <QuestionCard mode="key" question={q} value={row.letters} cancelled={row.cancelled}
                                            onChange={(letters) => setRow(q.no, { letters })} />
                                        <button type="button" onClick={() => setRow(q.no, { cancelled: !row.cancelled })}
                                            className="inline-flex items-center gap-1 text-xs font-medium text-muted-foreground hover:text-foreground">
                                            <Ban className="size-3.5" aria-hidden="true" />{row.cancelled ? "Rétablir la question" : "Annuler la question"}
                                        </button>
                                    </div>
                                );
                            })}
                            <div className="sticky bottom-3 z-10 flex flex-wrap justify-end gap-2">
                                <Button variant="outline" onClick={saveKey} disabled={!keyDirty || busy != null} className="bg-background shadow-md">
                                    {busy === "key" ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Save aria-hidden="true" />}Enregistrer le corrigé
                                </Button>
                                {!key.published && (
                                    <Button onClick={publishKey} disabled={busy != null || !published || missingKey > 0} className="shadow-md"
                                        title={!published ? "Publiez d'abord le test" : missingKey > 0 ? "Chaque question doit avoir sa réponse" : undefined}>
                                        <Send aria-hidden="true" />Publier le corrigé
                                    </Button>
                                )}
                            </div>
                        </>
                    )}
                </div>
                {/* the original next to the cards (desktop); a button on a phone */}
                <aside className="min-w-0">
                    <div className="lg:hidden">
                        <PdfButton path={`/api/v1/exams/${id}/${tab === "key" && exam.hasAnswerPdf ? "answer-pdf" : "test-pdf"}`} title={exam.title} label="Voir le PDF" />
                    </div>
                    <div className="sticky top-4 hidden max-h-[calc(100vh-2rem)] overflow-y-auto rounded-lg border bg-foreground/[0.03] p-2 lg:block">
                        <PdfPages key={`${tab}-${exam.hasAnswerPdf}`} path={`/api/v1/exams/${id}/${tab === "key" && exam.hasAnswerPdf ? "answer-pdf" : "test-pdf"}`} />
                    </div>
                </aside>
            </div>
        </Layout>
    );
}

function Warnings({ items }) {
    const [all, setAll] = useState(false);
    const shown = all ? items : items.slice(0, 5);
    return (
        <div className="rounded-md border border-warn/30 bg-warn/10 px-3 py-2 text-sm">
            <p className="flex items-center gap-2 font-medium text-warn"><TriangleAlert className="size-4" aria-hidden="true" />À vérifier ({items.length})</p>
            <ul className="mt-1 list-disc space-y-0.5 pl-6 text-foreground">{shown.map((w, i) => <li key={i}>{w}</li>)}</ul>
            {items.length > 5 && (
                <button type="button" onClick={() => setAll(!all)} className="mt-1 text-xs font-medium text-warn underline">{all ? "Moins" : `Tout voir`}</button>
            )}
        </div>
    );
}

function QuestionEditor({ q, i, count, locked, structureLocked, edit, move, remove, insert }) {
    const disabled = locked;
    const setOption = (o, text) => edit(i, { options: q.options.map((x, j) => (j === o ? text : x)) });
    return (
        <article className="rounded-lg border bg-card p-4">
            <header className="flex items-center justify-between gap-2">
                <p className="font-data text-xs text-subtle">Question {i + 1}{q.sourceNo != null && ` · n° ${q.sourceNo} du sujet`}</p>
                {!structureLocked && (
                    <div className="flex gap-1">
                        <Button variant="ghost" size="icon-sm" aria-label="Monter" disabled={i === 0} onClick={() => move(i, -1)}><ArrowUp /></Button>
                        <Button variant="ghost" size="icon-sm" aria-label="Descendre" disabled={i === count - 1} onClick={() => move(i, 1)}><ArrowDown /></Button>
                        <Button variant="ghost" size="icon-sm" aria-label="Insérer une question après" onClick={() => insert(i + 1)}><Plus /></Button>
                        <Button variant="ghost" size="icon-sm" aria-label="Supprimer la question" onClick={() => remove(i)}><Trash2 /></Button>
                    </div>
                )}
            </header>
            <label className="mt-2 block text-xs text-muted-foreground">Contexte (cas clinique partagé, facultatif)
                <textarea rows={q.context ? 3 : 1} value={q.context} disabled={disabled} onChange={(e) => edit(i, { context: e.target.value })} className={`${field} mt-1`} />
            </label>
            <label className="mt-2 block text-xs text-muted-foreground">Énoncé
                <textarea rows={2} value={q.stem} disabled={disabled} onChange={(e) => edit(i, { stem: e.target.value })} className={`${field} mt-1 font-medium`} />
            </label>
            <ul className="mt-2 space-y-1.5">
                {q.options.map((o, j) => (
                    <li key={j} className="flex items-center gap-2">
                        <span className="w-4 font-data text-xs font-semibold text-subtle">{letter(j)}</span>
                        <input value={o} disabled={disabled} onChange={(e) => setOption(j, e.target.value)} className={`${field} py-1.5`} aria-label={`Option ${letter(j)}`} />
                        {!structureLocked && q.options.length > 2 && (
                            <Button variant="ghost" size="icon-sm" aria-label={`Retirer l'option ${letter(j)}`}
                                onClick={() => edit(i, { options: q.options.filter((_, k) => k !== j) })}><X /></Button>
                        )}
                    </li>
                ))}
            </ul>
            <div className="mt-2 flex flex-wrap items-center justify-between gap-2">
                {!structureLocked && q.options.length < 6 ? (
                    <Button variant="ghost" size="sm" onClick={() => edit(i, { options: [...q.options, ""] })}><Plus aria-hidden="true" />Option</Button>
                ) : <span />}
                <label className="flex items-center gap-2 text-xs text-muted-foreground">Thème
                    <input list="topics" value={q.topic} maxLength={80} disabled={disabled} onChange={(e) => edit(i, { topic: e.target.value })}
                        placeholder="Pharmacologie" className={`${field} w-44 py-1`} />
                </label>
            </div>
        </article>
    );
}

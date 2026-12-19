// One test for the trainer (DESIGN.md §4.2, §4.4, rules 3, 7, 10, D-52): every question as read from
// the PDF with its answer from the RÉPONSES section on the same card, next to the original. The trainer
// checks both, corrects any mistake (text, options, the ticked answers, a cancelled question), ticks
// "J'ai vérifié", then "Publier le test": the test's title, given last (D-72: until then, its file's
// name), and when the results go out (D-64: required once the key is complete, else on the Résultats
// card when it is). A PDF with the answers
// highlighted in yellow can still fill the key instead (D-50). A test from photos (D-70) first collects
// its photos (PhotoCollector), then shows them next to the cards, each card with the answer the AI
// proposed and why, for the trainer to confirm or correct. Above the cards, the answers as a list (D-71).
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import {
    ArrowDown, ArrowLeft, ArrowUp, Ban, ChartColumn, ChevronDown, CircleCheck, Download, FileUp, LoaderCircle, Lock, Pencil, Plus, RotateCw, Save,
    Send, Sparkles, Trash2, TriangleAlert, X,
} from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { ErrorBanner, ListSkeleton, Notice } from "../components/page";
import { Button } from "@/components/ui/button";
import { Pill, PdfButton, PdfPages } from "../components/exam";
import { STATUS_LABEL, STATUS_TONE, dateTime, download, letter, localInput, resultsBody, resultsValid, tomorrowAt18 } from "../lib/exams";
import { ResultsChoice } from "../components/results";
import { Sheet, SheetContent, SheetDescription, SheetHeader, SheetTitle } from "@/components/ui/sheet";
import { BranchThemeFields, ThemeChips, ThemeTagger } from "../components/themes";
import { useThemes } from "../lib/themes";
import { plural, serverMessage } from "../lib/format";
import { PhotoCollector, PhotoPages } from "./PhotoExam";

let uid = 0;
// a question of the screen: its text and, on the same object, its answer (one tick per option), so
// the answer moves with its question and its options
const toDraft = (questions, rows) => {
    const byNo = Object.fromEntries(rows.map((r) => [r.questionNo, r]));
    return questions.map((q) => ({
        uid: ++uid, from: q.no, sourceNo: q.sourceNo, context: q.context ?? "", stem: q.stem, options: [...q.options],
        topic: q.topic ?? "", correct: q.options.map((_, i) => !!byNo[q.no]?.correctOptions.includes(letter(i))),
        // its branch and theme in the question bank (D-65)
        theme: q.theme ? { branch: q.theme.branch, name: q.theme.name } : null,
        // drawn from the platform's bank (D-66): it stays there, classified by its branch only
        platform: !!q.platform,
        cancelled: !!byNo[q.no]?.cancelled,
        // the answer the AI proposed for a test from photos (D-70), and why
        ai: q.aiLetters ? { letters: q.aiLetters, why: q.aiExplanation } : null,
    }));
};
const lettersOf = (q) => q.correct.map((c, i) => (c ? letter(i) : "")).join("");
const answered = (q) => q.cancelled || q.correct.some(Boolean);
// the reading's warnings about one question start with "Question N :" (N: its number when it was read)
const QUESTION_WARNING = /^Question (\d+) :/;
const field = "w-full rounded-md border bg-background px-3 py-2 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-60";

export default function ExamEditor() {
    const { id } = useParams();
    const navigate = useNavigate();
    const [exam, setExam] = useState(null);
    const [key, setKey] = useState(null);
    const [draft, setDraft] = useState([]);
    const [questionsDirty, setQuestionsDirty] = useState(false);
    const [keyDirty, setKeyDirty] = useState(false);
    const [verified, setVerified] = useState(false);
    // "Publier le test": the sheet, and when the results go out
    const [publishing, setPublishing] = useState(false);
    const [newTitle, setNewTitle] = useState("");
    const [choice, setChoice] = useState({ mode: null, at: tomorrowAt18() });
    const [pdf, setPdf] = useState("test-pdf");
    const [error, setError] = useState(null);
    const [notice, setNotice] = useState(null);
    const [busy, setBusy] = useState(null);
    const [answerPdfResult, setAnswerPdfResult] = useState(null);
    const { themes, reload: reloadThemes } = useThemes();
    const testPdfInput = useRef(null);
    const answerPdfInput = useRef(null);

    const load = useCallback(() => Promise.all([apiClient.get(`/api/v1/exams/${id}`), apiClient.get(`/api/v1/exams/${id}/key`)])
        .then(([e, k]) => {
            setError(null);
            setExam(e.data);
            setKey(k.data);
            setDraft(toDraft(e.data.questions, k.data.rows));
            setQuestionsDirty(false);
            setKeyDirty(false);
        })
        .catch((err) => setError(serverMessage(err, "Le test n'a pas pu être chargé."))), [id]);
    useEffect(() => { load(); }, [load]);

    // while the questions are being read (the standard format takes a second, the AI up to a minute)
    useEffect(() => {
        if (exam?.status !== "EXTRACTING") return undefined;
        const t = setInterval(load, 1500);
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

    // the themes to suggest on the cards, per branch: the formation's, and those typed on this page
    const themeNames = useMemo(() => {
        const out = { COMMUN: new Set(), SPECIALITE: new Set() };
        themes.forEach((t) => out[t.branch]?.add(t.name));
        draft.forEach((q) => q.theme?.name?.trim() && out[q.theme.branch]?.add(q.theme.name.trim()));
        return { COMMUN: [...out.COMMUN].sort(), SPECIALITE: [...out.SPECIALITE].sort() };
    }, [themes, draft]);
    // the reading's warnings: those about one question go on its card, the others on top
    const { general, byQuestion } = useMemo(() => {
        const out = { general: [], byQuestion: {} };
        for (const w of exam?.warnings ?? []) {
            const m = QUESTION_WARNING.exec(w);
            if (m) (out.byQuestion[m[1]] ??= []).push(w.replace(QUESTION_WARNING, "").trim());
            else out.general.push(w);
        }
        return out;
    }, [exam?.warnings]);

    if (!exam || !key) return <Layout active="tests" wide>{error ? <ErrorBanner message={error} onRetry={load} /> : <ListSkeleton />}</Layout>;

    const published = exam.status === "PUBLISHED";
    const photos = exam.testFile === "IMAGES";
    const source = photos ? "les photos" : exam.testFile === "WORD" ? "le fichier Word" : "le PDF";
    const reading = exam.status === "EXTRACTING";
    const structureLocked = exam.locked || exam.keyPublished;
    const dirty = questionsDirty || keyDirty;
    const missing = draft.filter((q) => !answered(q)).length;
    const cancelledCount = draft.filter((q) => q.cancelled).length;
    const flagged = draft.filter((q) => byQuestion[q.from]?.length).length;

    const change = (i, patch, kind = "question") => {
        setDraft((d) => d.map((q, j) => (j === i ? { ...q, ...patch } : q)));
        if (kind === "question") setQuestionsDirty(true);
        else setKeyDirty(true);
        setVerified(false);
    };
    const reshape = (fn) => { setDraft(fn); setQuestionsDirty(true); setKeyDirty(true); setVerified(false); };
    const move = (i, by) => reshape((d) => { const n = [...d]; [n[i], n[i + by]] = [n[i + by], n[i]]; return n; });
    const remove = (i) => reshape((d) => d.filter((_, j) => j !== i));
    const insert = (i) => reshape((d) => [...d.slice(0, i), {
        uid: ++uid, from: null, sourceNo: null, context: "", stem: "", options: ["", ""], topic: "", correct: [false, false], cancelled: false,
        theme: d[i - 1]?.theme ?? null,
    }, ...d.slice(i)]);

    // the questions first (their key rows follow them on the server), then the whole key as shown
    const save = () => {
        if (key.published && keyDirty && !window.confirm("Le corrigé est publié : tous les étudiants déjà corrigés seront recorrigés. Continuer ?")) return;
        run("save", async () => {
            if (questionsDirty) {
                await apiClient.put(`/api/v1/exams/${id}/questions`, {
                    questions: draft.map((q) => {
                        const theme = q.theme?.name?.trim() ? { branch: q.theme.branch, name: q.theme.name.trim() } : null;
                        return { from: q.from, sourceNo: q.sourceNo, context: q.context || null, stem: q.stem, options: q.options,
                            topic: theme?.name ?? (q.topic || null), theme };
                    }),
                });
            }
            if (keyDirty || (questionsDirty && !key.published)) {
                const rows = draft.map((q, i) => ({ questionNo: i + 1, correctOptions: lettersOf(q), cancelled: q.cancelled }))
                    .filter((r) => r.correctOptions || r.cancelled);
                await apiClient.put(`/api/v1/exams/${id}/key`, { rows });
            }
            await load();
        }, key.published && keyDirty ? "Enregistré : les notes ont été recalculées." : "Enregistré.");
    };

    // every question has its answer: publishing asks when the results go out (D-64)
    const keyComplete = draft.length > 0 && missing === 0;
    const publish = () => {
        if (dirty) return setError("Enregistrez d'abord vos modifications.");
        if (!verified) return setError("Cochez « J'ai vérifié » une fois chaque question et sa réponse contrôlées.");
        setError(null);
        setNewTitle(exam.title);
        setPublishing(true);
        return undefined;
    };
    const confirmPublish = () => run("publish", async () => {
        await apiClient.post(`/api/v1/exams/${id}/publish`, { title: newTitle.trim(), ...(keyComplete ? resultsBody(choice) : {}) });
        setPublishing(false);
        await load();
    }, keyComplete && choice.mode === "at" ? `Le test est publié. Résultats le ${dateTime(new Date(choice.at).toISOString())}.` : "Le test est publié.");
    const setResults = (body, done) => run("results", async () => {
        await apiClient.put(`/api/v1/exams/${id}/results`, body);
        await load();
    }, done);
    const rerun = () => {
        if (!window.confirm(`Relire ${photos ? "les photos" : "le fichier"} ? Les questions et le corrigé actuels seront remplacés.`)) return;
        run("rerun", async () => { await apiClient.post(`/api/v1/exams/${id}/extraction`); await load(); });
    };
    const destroy = () => {
        if (!window.confirm(`Supprimer « ${exam.title} » avec ses questions, son corrigé et ses ${photos ? "photos" : "PDF"} ?`)) return;
        run("delete", async () => { await apiClient.delete(`/api/v1/exams/${id}`); navigate("/tests", { replace: true }); });
    };
    const upload = (path, file) => {
        const form = new FormData();
        form.append("file", file);
        return apiClient.put(`/api/v1/exams/${id}/${path}`, form);
    };
    const replaceTestPdf = (file) => run("testpdf", async () => { await upload("test-pdf", file); await load(); },
        "Nouveau fichier déposé : ses questions sont en cours de lecture.");
    const word = exam.testFile === "WORD";
    const uploadAnswerPdf = (file) => run("answerpdf", async () => {
        setAnswerPdfResult((await upload("answer-pdf", file)).data);
        await load();
    });

    // a test from photos still collecting them: only the photos, until "Terminer"
    if (exam.status === "COLLECTING")
        return (
            <Layout active="tests" wide>
                <Link to="/tests" className="inline-flex items-center gap-1 text-sm text-muted-foreground hover:text-foreground"><ArrowLeft className="size-4" aria-hidden="true" />Importer des tests</Link>
                <header className="mt-3 flex flex-wrap items-start justify-between gap-3">
                    <div>
                        <h1 className="text-xl font-semibold tracking-tight text-foreground">{exam.title}</h1>
                        <div className="mt-2"><Pill tone={STATUS_TONE[exam.status]}>{STATUS_LABEL[exam.status]}</Pill></div>
                    </div>
                    <Button variant="outline" size="sm" onClick={destroy} disabled={busy != null}><Trash2 aria-hidden="true" />Supprimer</Button>
                </header>
                {error && <div className="mt-4"><ErrorBanner message={error} /></div>}
                <PhotoCollector exam={exam} onChange={(data) => setExam((e) => ({ ...e, ...data }))} />
            </Layout>
        );

    return (
        <Layout active="tests" full>
            <Link to="/tests" className="inline-flex items-center gap-1 text-sm text-muted-foreground hover:text-foreground"><ArrowLeft className="size-4" aria-hidden="true" />Importer des tests</Link>
            <header className="mt-3 flex flex-wrap items-start justify-between gap-3">
                <div>
                    <h1 className="text-xl font-semibold tracking-tight text-foreground">{exam.title}</h1>
                    {!published && <p className="mt-0.5 text-xs text-muted-foreground">Le titre se donne (ou se change) en publiant le test.</p>}
                    <div className="mt-2 flex flex-wrap gap-2">
                        <Pill tone={STATUS_TONE[exam.status]}>{reading && <LoaderCircle className="size-3 animate-spin" aria-hidden="true" />}{STATUS_LABEL[exam.status]}</Pill>
                        <Pill tone={key.published ? "ok" : "neutral"}>{key.published ? "Corrigé publié" : "Corrigé non publié"}</Pill>
                        {exam.locked && <Pill tone="neutral"><Lock className="size-3" aria-hidden="true" />Questions verrouillées</Pill>}
                    </div>
                </div>
                <div className="flex flex-wrap gap-2">
                    {published && <Button asChild variant="outline" size="sm"><Link to={`/resultats/${id}`}><ChartColumn aria-hidden="true" />Résultats</Link></Button>}
                    {!published && !reading && (
                        <Button variant="outline" size="sm" onClick={rerun} disabled={busy != null}><RotateCw aria-hidden="true" />{photos ? "Relire les photos" : "Relire le fichier"}</Button>
                    )}
                    {!published && (
                        <>
                            {!photos && <input ref={testPdfInput} type="file" accept=".pdf,application/pdf,.docx,application/vnd.openxmlformats-officedocument.wordprocessingml.document" className="sr-only"
                                onChange={(e) => { const f = e.target.files?.[0]; e.target.value = ""; if (f) replaceTestPdf(f); }} />}
                            {!photos && <Button variant="outline" size="sm" onClick={() => testPdfInput.current?.click()} disabled={busy != null}><FileUp aria-hidden="true" />Autre fichier (PDF ou Word)</Button>}
                            <Button variant="outline" size="sm" onClick={destroy} disabled={busy != null}><Trash2 aria-hidden="true" />Supprimer</Button>
                        </>
                    )}
                </div>
            </header>

            <div className="mt-4 space-y-2">
                {error && <ErrorBanner message={error} />}
                {notice && <Notice>{notice}</Notice>}
                {reading && (
                    <p className="flex items-center gap-2 rounded-md border bg-card px-3 py-2 text-sm text-muted-foreground">
                        <LoaderCircle className="size-4 animate-spin" aria-hidden="true" />
                        {photos ? "L'IA lit les questions sur les photos, puis propose les réponses… (une à deux minutes)" : "Lecture des questions et des réponses du fichier…"}
                    </p>
                )}
                {exam.status === "EXTRACTION_FAILED" && (
                    <ErrorBanner message={`${exam.extractionError} Vous pouvez ${photos ? "relire les photos" : "relire le fichier, en déposer un autre,"} ou saisir les questions à la main ci-dessous.`} />
                )}
                {general.length > 0 && <Warnings items={general} />}
            </div>

            {published && <ResultsCard exam={exam} keyView={key} missing={missing} dirty={dirty} busy={busy} onSet={setResults} />}

            {/* what the test is about: any mix of the two branches' themes (D-62), saved at once */}
            <details className="mt-4 rounded-lg border bg-card" open={!exam.themes?.length}>
                <summary className="flex cursor-pointer flex-wrap items-center gap-2 px-4 py-3 text-sm font-medium text-foreground">
                    Branches et thèmes du test
                    {exam.themes?.length > 0 && <ThemeChips themes={exam.themes} className="font-normal" />}
                </summary>
                <div className="border-t px-4 py-3">
                    <ThemeTagger value={exam.themes ?? []} themes={themes} disabled={busy != null}
                        onChange={(next) => run("themes", async () => {
                            const { data } = await apiClient.put(`/api/v1/exams/${id}/themes`, { themes: next.map((t) => ({ branch: t.branch, name: t.name })) });
                            setExam((e) => ({ ...e, themes: data.themes }));
                            reloadThemes();
                        })} />
                    {!reading && draft.length > 0 && (
                        <ClassifyQuestions exam={exam} themes={themes} unclassified={draft.filter((q) => !q.platform && !q.theme?.name?.trim()).length}
                            disabled={busy != null || questionsDirty}
                            onClassify={(body) => run("classify", async () => {
                                await apiClient.post(`/api/v1/exams/${id}/classify`, body);
                                await load();
                                reloadThemes();
                            }, "Questions classées : elles sont dans la banque de questions.")} />
                    )}
                </div>
            </details>

            {!reading && draft.length > 0 && (
                <p className="mt-4 text-sm text-muted-foreground">
                    {draft.length} {plural(draft.length, "question")} · {draft.length - missing} avec leur réponse
                    {cancelledCount > 0 && ` (${cancelledCount} ${plural(cancelledCount, "annulée")})`}
                    {missing > 0 && <span className="font-medium text-warn"> · {missing} sans réponse</span>}
                    {flagged > 0 && <span className="font-medium text-warn"> · {flagged} {plural(flagged, "signalée")} à la lecture</span>}
                    . Vérifiez chaque carte avec {source} : le texte, les options et les bonnes réponses cochées{photos && " (proposées par l'IA)"}.
                </p>
            )}

            <div className="mt-4 grid gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(0,0.85fr)]">
                <div className="min-w-0 space-y-4">
                    {!reading && draft.length > 0 && <AnswerList draft={draft} keyDirty={keyDirty} change={change} />}
                    {exam.locked && <p className="flex items-center gap-2 text-sm text-muted-foreground"><Lock className="size-4" aria-hidden="true" />Des étudiants ont commencé : le texte des questions ne change plus. Les réponses se corrigent encore, et une question fausse s'annule.</p>}
                    {!exam.locked && exam.keyPublished && <p className="text-sm text-muted-foreground">Le corrigé est publié : seuls le texte des questions et les réponses peuvent encore être corrigés.</p>}
                    {Object.entries(themeNames).map(([b, names]) => (
                        <datalist key={b} id={`themes-${b}`}>{names.map((t) => <option key={t} value={t} />)}</datalist>
                    ))}
                    {draft.map((q, i) => (
                        <QuestionReview key={q.uid} q={q} i={i} count={draft.length} reading={reading} locked={exam.locked}
                            structureLocked={structureLocked} flags={byQuestion[q.from] ?? []}
                            change={change} move={move} remove={remove} insert={insert} />
                    ))}
                    {!structureLocked && !reading && (
                        <Button variant="outline" onClick={() => insert(draft.length)}><Plus aria-hidden="true" />Ajouter une question</Button>
                    )}

                    {!reading && (
                        <section className="rounded-lg border bg-card p-4 text-sm">
                            <h2 className="font-semibold text-foreground">Autre source du corrigé (facultatif)</h2>
                            <p className="mt-1 text-muted-foreground">
                                Sans section RÉPONSES, déposez le sujet avec les bonnes réponses surlignées en jaune : l'application les coche pour vous.
                            </p>
                            <input ref={answerPdfInput} type="file" accept="application/pdf" className="sr-only"
                                onChange={(e) => { const f = e.target.files?.[0]; e.target.value = ""; if (f) uploadAnswerPdf(f); }} />
                            <div className="mt-3 flex flex-wrap gap-2">
                                <Button variant="outline" size="sm" onClick={() => answerPdfInput.current?.click()} disabled={busy != null}>
                                    {busy === "answerpdf" ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <FileUp aria-hidden="true" />}
                                    {exam.hasAnswerPdf ? "Remplacer le PDF surligné" : "Déposer un PDF surligné"}
                                </Button>
                            </div>
                            {answerPdfResult && (
                                <div className="mt-3 space-y-2">
                                    <p className="text-foreground">{answerPdfResult.keyFilled} {plural(answerPdfResult.keyFilled, "réponse remplie", "réponses remplies")} depuis les surlignages.</p>
                                    {answerPdfResult.warnings.length > 0 && <Warnings items={answerPdfResult.warnings} />}
                                </div>
                            )}
                        </section>
                    )}

                    {!reading && (
                        <div className="sticky bottom-3 z-10 flex flex-wrap items-center justify-end gap-2 rounded-lg border bg-background/95 p-2 shadow-md backdrop-blur">
                            {!published && (
                                <label className="mr-auto flex items-center gap-2 px-1 text-sm text-foreground">
                                    <input type="checkbox" className="size-4 accent-primary" checked={verified} disabled={dirty || draft.length === 0}
                                        onChange={(e) => setVerified(e.target.checked)} />
                                    J'ai vérifié chaque question et sa réponse avec {photos ? "les photos" : word ? "le fichier" : "le PDF"}
                                </label>
                            )}
                            <Button variant="outline" onClick={save} disabled={!dirty || busy != null}>
                                {busy === "save" ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Save aria-hidden="true" />}Enregistrer
                            </Button>
                            {exam.status === "DRAFT" && (
                                <Button onClick={publish} disabled={busy != null || dirty || !verified || draft.length === 0}
                                    title={dirty ? "Enregistrez d'abord" : !verified ? "Cochez « J'ai vérifié »" : undefined}>
                                    {busy === "publish" ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Send aria-hidden="true" />}Publier le test
                                </Button>
                            )}
                        </div>
                    )}
                </div>

                {/* the original next to the cards (desktop); a button on a phone. A Word file has no PDF:
                    its text, as the app read it, and the file to download */}
                <aside className="min-w-0 space-y-2">
                    {word && <WordSource id={id} reading={reading} />}
                    {photos && <PhotoPages id={id} count={exam.images} />}
                    {!word && !photos && exam.hasAnswerPdf && (
                        <div className="inline-flex rounded-md border p-0.5 text-sm" role="group" aria-label="PDF affiché">
                            {[["test-pdf", "Sujet"], ["answer-pdf", "PDF surligné"]].map(([p, label]) => (
                                <button key={p} type="button" aria-pressed={pdf === p} onClick={() => setPdf(p)}
                                    className={`rounded px-3 py-1 outline-none focus-visible:ring-2 focus-visible:ring-ring ${pdf === p ? "bg-primary text-primary-foreground" : "text-muted-foreground hover:text-foreground"}`}>
                                    {label}
                                </button>
                            ))}
                        </div>
                    )}
                    {!word && !photos && (
                        <>
                            <div className="lg:hidden">
                                <PdfButton path={`/api/v1/exams/${id}/${exam.hasAnswerPdf ? pdf : "test-pdf"}`} title={exam.title} label="Voir le PDF" />
                            </div>
                            <div className="sticky top-4 hidden max-h-[calc(100vh-2rem)] overflow-y-auto rounded-lg border bg-foreground/[0.03] p-2 lg:block">
                                <PdfPages key={`${pdf}-${exam.hasAnswerPdf}`} path={`/api/v1/exams/${id}/${exam.hasAnswerPdf ? pdf : "test-pdf"}`} />
                            </div>
                        </>
                    )}
                </aside>
            </div>
            <Sheet open={publishing} onOpenChange={(open) => !busy && setPublishing(open)}>
                <SheetContent side="bottom" className="mx-auto max-h-[90vh] max-w-xl gap-0 overflow-y-auto rounded-t-lg font-ui">
                    <SheetHeader>
                        <SheetTitle>Publier le test</SheetTitle>
                        <SheetDescription>Les étudiants le verront et pourront répondre. La publication est définitive.</SheetDescription>
                    </SheetHeader>
                    <div className="space-y-4 px-4 pb-6">
                        <label className="block text-sm">
                            <span className="font-medium text-foreground">Titre du test</span>
                            <input value={newTitle} onChange={(e) => setNewTitle(e.target.value)} maxLength={200} placeholder="Concours blanc n°3"
                                disabled={busy != null} onFocus={(e) => e.target.select()} enterKeyHint="done"
                                className={`${field} mt-1 h-10`} />
                            <span className="mt-1 block text-xs text-muted-foreground">Le titre que verront les étudiants.</span>
                        </label>
                        {keyComplete ? <ResultsChoice value={choice} onChange={setChoice} disabled={busy != null} />
                            : (
                                <p className="rounded-md border border-warn/30 bg-warn/10 px-3 py-2 text-sm text-foreground">
                                    {missing} {plural(missing, "question")} sans réponse : vous choisirez quand les étudiants verront leurs résultats
                                    une fois toutes les réponses cochées (carte « Résultats » de cette page).
                                </p>
                            )}
                        <div className="flex justify-end gap-2">
                            <Button variant="ghost" onClick={() => setPublishing(false)} disabled={busy != null}>Annuler</Button>
                            <Button onClick={confirmPublish} disabled={busy != null || !newTitle.trim() || (keyComplete && !resultsValid(choice))}
                                title={!newTitle.trim() ? "Donnez un titre au test" : keyComplete && !resultsValid(choice) ? "Choisissez quand les résultats seront visibles" : undefined}>
                                {busy === "publish" ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Send aria-hidden="true" />}Publier le test
                            </Button>
                        </div>
                    </div>
                </SheetContent>
            </Sheet>
        </Layout>
    );
}

// Every question in the bank at once (D-65): a branch, each question under its own label from the
// file ("Thème :", "Bloc …"), else the theme typed here; the ones already classified stay, unless asked
function ClassifyQuestions({ exam, themes, unclassified, disabled, onClassify }) {
    const [branch, setBranch] = useState(exam.branch ?? "COMMUN");
    const [theme, setTheme] = useState("");
    const [overwrite, setOverwrite] = useState(false);
    return (
        <div className="mt-4 space-y-3 border-t pt-4">
            <p className="text-sm text-foreground">
                <strong className="font-semibold">Classer les questions</strong>
                {" · "}{unclassified > 0 ? `${unclassified} ${plural(unclassified, "question")} non ${plural(unclassified, "classée")}` : "toutes sont classées"}
            </p>
            <p className="text-xs text-muted-foreground">
                Chaque question prend le thème de sa ligne « Thème : » ou de son titre « Bloc … » dans le fichier, dans la branche choisie ;
                le thème ci-dessous (facultatif) sert pour les autres. Une question se reclasse aussi une à une sur sa carte.
            </p>
            <BranchThemeFields branch={branch} onBranch={setBranch} theme={theme} onTheme={setTheme} themes={themes} disabled={disabled} />
            <div className="flex flex-wrap items-center justify-between gap-2">
                <label className="flex items-center gap-2 text-sm text-foreground">
                    <input type="checkbox" className="size-4 accent-primary" checked={overwrite} onChange={(e) => setOverwrite(e.target.checked)} disabled={disabled} />
                    Reclasser aussi les questions déjà classées
                </label>
                <Button size="sm" disabled={disabled || (!overwrite && unclassified === 0)} title={disabled ? "Enregistrez d'abord vos modifications" : undefined}
                    onClick={() => onClassify({ branch, theme: theme.trim() || null, overwrite })}>
                    Classer les questions
                </Button>
            </div>
        </div>
    );
}

// Once the test is published, when its results go out (D-64): out already; set for a date (change it,
// or release now); to choose (the key is complete); or waiting for the missing answers
function ResultsCard({ exam, keyView, missing, dirty, busy, onSet }) {
    const [editing, setEditing] = useState(false);
    const [choice, setChoice] = useState({ mode: exam.resultsAt ? "at" : null, at: exam.resultsAt ? localInput(exam.resultsAt) : tomorrowAt18() });
    const box = "mt-4 rounded-lg border p-4 text-sm";
    if (keyView.published)
        return (
            <p className={`${box} flex items-center gap-2 border-ok/30 bg-ok/10 text-foreground`}>
                <CircleCheck className="size-4 shrink-0 text-ok" aria-hidden="true" />
                Résultats publiés{keyView.publishedAt && ` le ${dateTime(keyView.publishedAt)}`} : chaque copie envoyée est corrigée dès son envoi.
            </p>
        );
    if (missing > 0)
        return (
            <p className={`${box} border-warn/30 bg-warn/10 text-foreground`}>
                <strong className="font-semibold">Résultats :</strong> il manque la réponse de {missing} {plural(missing, "question")}. Cochez-les (ou
                annulez-les) et enregistrez : vous choisirez alors quand les étudiants verront leurs résultats.
            </p>
        );
    const save = () => onSet(resultsBody(choice), choice.mode === "now" ? "Résultats publiés : les copies envoyées sont corrigées."
        : `Résultats programmés le ${dateTime(new Date(choice.at).toISOString())}.`);
    const scheduled = exam.resultsAt && !editing;
    return (
        <section className={`${box} ${scheduled ? "bg-card" : "border-primary/40 bg-primary/[0.04]"}`}>
            {scheduled ? (
                <div className="flex flex-wrap items-center justify-between gap-3">
                    <p className="text-foreground">
                        <strong className="font-semibold">Résultats le {dateTime(exam.resultsAt)}.</strong> Les copies envoyées d'ici là seront corrigées à ce moment-là.
                    </p>
                    <div className="flex flex-wrap gap-2">
                        <Button variant="outline" size="sm" disabled={busy != null || dirty} onClick={() => setEditing(true)}>Modifier la date</Button>
                        <Button size="sm" disabled={busy != null || dirty}
                            onClick={() => window.confirm("Publier les résultats maintenant ? Les copies envoyées sont corrigées et les étudiants prévenus. C'est définitif.")
                                && onSet({ now: true }, "Résultats publiés : les copies envoyées sont corrigées.")}>
                            <Send aria-hidden="true" />Publier maintenant
                        </Button>
                    </div>
                </div>
            ) : (
                <div className="space-y-3">
                    <ResultsChoice value={choice} onChange={setChoice} disabled={busy != null} />
                    <div className="flex justify-end gap-2">
                        {editing && <Button variant="ghost" size="sm" onClick={() => setEditing(false)}>Annuler</Button>}
                        <Button size="sm" onClick={() => { setEditing(false); save(); }} disabled={busy != null || dirty || !resultsValid(choice)}
                            title={dirty ? "Enregistrez d'abord" : undefined}>
                            {busy === "results" ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Send aria-hidden="true" />}Valider
                        </Button>
                    </div>
                </div>
            )}
        </section>
    );
}

// the Word file's text as the app read it (its automatic numbering written out), to check the cards
// against; and the file itself
function WordSource({ id, reading }) {
    const [source, setSource] = useState(null);
    const [error, setError] = useState(null);
    useEffect(() => {
        if (reading) return;
        apiClient.get(`/api/v1/exams/${id}/test-text`).then((r) => setSource(r.data))
            .catch((err) => setError(serverMessage(err, "Le texte du fichier n'a pas pu être chargé.")));
    }, [id, reading]);
    return (
        <div className="space-y-2 lg:sticky lg:top-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
                <p className="text-sm font-medium text-foreground">Texte du fichier Word</p>
                <Button variant="outline" size="sm" onClick={() => download(`/api/v1/exams/${id}/test-pdf`, source?.fileName ?? "test.docx")}>
                    <Download aria-hidden="true" />Télécharger le Word
                </Button>
            </div>
            {error && <ErrorBanner message={error} />}
            {source && (
                <pre className="max-h-[calc(100vh-7rem)] overflow-y-auto whitespace-pre-wrap rounded-lg border bg-foreground/[0.03] p-3 font-data text-xs leading-relaxed text-foreground max-lg:max-h-80">
                    {source.text}
                </pre>
            )}
        </div>
    );
}

// the answer the AI proposed (D-70): it filled the ticks below; the trainer confirms or changes them
function AiSuggestion({ ai, current, cancelled, count }) {
    const letters = ai.letters.split("").filter((l) => l.charCodeAt(0) - 65 < count);
    const changed = !cancelled && current !== ai.letters;
    return (
        <div className="mt-2 rounded-md border border-primary/30 bg-primary/[0.05] px-3 py-2 text-xs text-foreground">
            <p className="flex flex-wrap items-center gap-1.5 font-medium">
                <Sparkles className="size-3.5 text-primary" aria-hidden="true" />
                Réponse proposée par l'IA : {letters.join(", ") || "—"}
                {changed && <span className="font-normal text-warn">· vous l'avez modifiée</span>}
            </p>
            {ai.why && <p className="mt-0.5 text-muted-foreground">{ai.why}</p>}
        </div>
    );
}

// The answers at a glance (D-71), to check against the trainer's own key from a phone: one line per
// question, "1) a, b, c", in the RÉPONSES section's lowercase. "Réviser les réponses" turns each line
// into its letters to tap; a tap on the number shows the question. It edits the same draft as the cards,
// so "Enregistrer" saves both.
function AnswerList({ draft, keyDirty, change }) {
    const [reviewing, setReviewing] = useState(false);
    const [open, setOpen] = useState(null);
    const printed = (q, i) => q.sourceNo != null && q.sourceNo !== i + 1;
    const small = (q) => lettersOf(q).toLowerCase().split("").join(", ");
    return (
        <section className="rounded-lg border bg-card p-4" aria-labelledby="answers-title">
            <h2 id="answers-title" className="text-sm font-semibold text-foreground">Réponses</h2>
            {!reviewing ? (
                <>
                    <ol className="mt-2 columns-2 gap-x-6 font-data text-sm sm:columns-3 xl:columns-4">
                        {draft.map((q, i) => (
                            <li key={q.uid} className="break-inside-avoid py-0.5">
                                <span className="text-subtle">{i + 1})</span>{" "}
                                {q.cancelled ? <span className="text-muted-foreground">annulée</span>
                                    : answered(q) ? <span className="font-semibold text-foreground">{small(q)}</span>
                                    : <span className="font-medium text-warn">sans réponse</span>}
                                {printed(q, i) && <span className="text-xs text-subtle"> · n° {q.sourceNo}</span>}
                            </li>
                        ))}
                    </ol>
                    <Button variant="outline" size="sm" className="mt-3" onClick={() => setReviewing(true)}><Pencil aria-hidden="true" />Réviser les réponses</Button>
                </>
            ) : (
                <>
                    <p className="mt-1 text-xs text-muted-foreground">
                        Touchez une lettre pour la cocher ou la décocher. Touchez le numéro pour voir la question.
                    </p>
                    <ol className="mt-2 divide-y">
                        {draft.map((q, i) => (
                            <li key={q.uid} className="py-1.5">
                                <div className="flex flex-wrap items-center gap-1.5">
                                    <button type="button" onClick={() => setOpen(open === q.uid ? null : q.uid)} aria-expanded={open === q.uid}
                                        aria-label={`Voir la question ${i + 1}`}
                                        className="flex h-9 w-14 items-center gap-0.5 rounded-md font-data text-sm text-subtle outline-none hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring">
                                        {i + 1})<ChevronDown className={`size-3.5 transition-transform ${open === q.uid ? "rotate-180" : ""}`} aria-hidden="true" />
                                    </button>
                                    {q.options.map((_, j) => (
                                        <button key={j} type="button" aria-pressed={q.correct[j]} disabled={q.cancelled}
                                            aria-label={`Question ${i + 1} : ${letter(j)} est une bonne réponse`}
                                            onClick={() => change(i, { correct: q.correct.map((c, k) => (k === j ? !c : c)) }, "key")}
                                            className={`size-9 rounded-md border font-data text-sm font-semibold outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-40 ${
                                                q.correct[j] ? "border-2 border-ok bg-ok/15 text-ok" : "bg-background text-muted-foreground hover:text-foreground"}`}>
                                            {letter(j).toLowerCase()}
                                        </button>
                                    ))}
                                    {q.cancelled && <span className="text-xs text-muted-foreground">annulée</span>}
                                    {!q.cancelled && !answered(q) && <span className="text-xs font-medium text-warn">sans réponse</span>}
                                </div>
                                {open === q.uid && (
                                    <div className="mt-2 space-y-1.5 rounded-md bg-foreground/[0.03] px-3 py-2 text-sm">
                                        {printed(q, i) && <p className="font-data text-xs text-subtle">n° {q.sourceNo} du sujet</p>}
                                        {q.context && <p className="whitespace-pre-wrap text-muted-foreground">{q.context}</p>}
                                        <p className="whitespace-pre-wrap font-medium text-foreground">{q.stem || "(énoncé vide)"}</p>
                                        <ul className="space-y-0.5">
                                            {q.options.map((o, j) => (
                                                <li key={j} className={q.correct[j] ? "font-medium text-ok" : "text-foreground"}>
                                                    <span className="font-data">{letter(j).toLowerCase()})</span> {o}
                                                </li>
                                            ))}
                                        </ul>
                                        {q.ai && <AiSuggestion ai={q.ai} current={lettersOf(q)} cancelled={q.cancelled} count={q.options.length} />}
                                        <Button variant="ghost" size="sm" onClick={() => change(i, { cancelled: !q.cancelled }, "key")}>
                                            <Ban aria-hidden="true" />{q.cancelled ? "Rétablir la question" : "Annuler la question"}
                                        </Button>
                                    </div>
                                )}
                            </li>
                        ))}
                    </ol>
                    <div className="mt-3 flex flex-wrap items-center justify-end gap-2">
                        {keyDirty && <p className="mr-auto text-xs text-warn">Pas encore enregistré : « Enregistrer » en bas de l'écran.</p>}
                        <Button size="sm" onClick={() => { setReviewing(false); setOpen(null); }}>Terminé</Button>
                    </div>
                </>
            )}
        </section>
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

// one question and its answer: the text (locked once students have started), one tick per option for
// the correct ones, "Annuler la question", and what the reading flagged
function QuestionReview({ q, i, count, reading, locked, structureLocked, flags, change, move, remove, insert }) {
    const textDisabled = locked || reading;
    const setOption = (o, text) => change(i, { options: q.options.map((x, j) => (j === o ? text : x)) });
    const toggle = (o) => change(i, { correct: q.correct.map((c, j) => (j === o ? !c : c)) }, "key");
    const status = q.cancelled ? ["neutral", <><Ban className="size-3" aria-hidden="true" />Annulée</>]
        : answered(q) ? ["ok", <><CircleCheck className="size-3" aria-hidden="true" />Réponse : {lettersOf(q).split("").join(", ")}</>]
        : ["warn", <><TriangleAlert className="size-3" aria-hidden="true" />Pas de réponse</>];
    return (
        <article className={`rounded-lg border bg-card p-4 ${!answered(q) || flags.length ? "border-warn/50" : ""} ${q.cancelled ? "opacity-75" : ""}`}>
            <header className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex flex-wrap items-center gap-2">
                    <p className="font-data text-xs text-subtle">Question {i + 1}{q.sourceNo != null && ` · n° ${q.sourceNo} du sujet`}</p>
                    <Pill tone={status[0]}>{status[1]}</Pill>
                </div>
                {!structureLocked && !reading && (
                    <div className="flex gap-1">
                        <Button variant="ghost" size="icon-sm" aria-label="Monter" disabled={i === 0} onClick={() => move(i, -1)}><ArrowUp /></Button>
                        <Button variant="ghost" size="icon-sm" aria-label="Descendre" disabled={i === count - 1} onClick={() => move(i, 1)}><ArrowDown /></Button>
                        <Button variant="ghost" size="icon-sm" aria-label="Insérer une question après" onClick={() => insert(i + 1)}><Plus /></Button>
                        <Button variant="ghost" size="icon-sm" aria-label="Supprimer la question" onClick={() => remove(i)}><Trash2 /></Button>
                    </div>
                )}
            </header>
            {flags.length > 0 && (
                <ul className="mt-2 space-y-0.5 rounded-md bg-warn/10 px-3 py-2 text-xs text-foreground">
                    {flags.map((f, k) => <li key={k} className="flex gap-1.5"><TriangleAlert className="mt-0.5 size-3 shrink-0 text-warn" aria-hidden="true" />{f}</li>)}
                </ul>
            )}
            {q.ai && <AiSuggestion ai={q.ai} current={lettersOf(q)} cancelled={q.cancelled} count={q.options.length} />}
            <label className="mt-2 block text-xs text-muted-foreground">Contexte (cas clinique partagé, facultatif)
                <textarea rows={q.context ? 3 : 1} value={q.context} disabled={textDisabled} onChange={(e) => change(i, { context: e.target.value })} className={`${field} mt-1`} />
            </label>
            <label className="mt-2 block text-xs text-muted-foreground">Énoncé
                <textarea rows={2} value={q.stem} disabled={textDisabled} onChange={(e) => change(i, { stem: e.target.value })} className={`${field} mt-1 font-medium`} />
            </label>
            <p className="mt-3 text-xs text-muted-foreground">Options — cochez la ou les bonnes réponses</p>
            <ul className="mt-1 space-y-1.5">
                {q.options.map((o, j) => (
                    <li key={j} className={`flex items-center gap-2 rounded-md border px-2 py-1 ${q.correct[j] ? "border-ok/50 bg-ok/10" : "border-transparent"}`}>
                        <input type="checkbox" className="size-4 shrink-0 accent-primary" checked={q.correct[j]} disabled={reading || q.cancelled}
                            onChange={() => toggle(j)} aria-label={`${letter(j)} est une bonne réponse`} />
                        <span className="w-4 font-data text-xs font-semibold text-subtle">{letter(j)}</span>
                        <input value={o} disabled={textDisabled} onChange={(e) => setOption(j, e.target.value)} className={`${field} py-1.5`} aria-label={`Option ${letter(j)}`} />
                        {!structureLocked && !reading && q.options.length > 2 && (
                            <Button variant="ghost" size="icon-sm" aria-label={`Retirer l'option ${letter(j)}`}
                                onClick={() => change(i, { options: q.options.filter((_, k) => k !== j), correct: q.correct.filter((_, k) => k !== j) })}><X /></Button>
                        )}
                    </li>
                ))}
            </ul>
            <div className="mt-2 flex flex-wrap items-center justify-between gap-2">
                <div className="flex flex-wrap items-center gap-1">
                    {!structureLocked && !reading && q.options.length < 6 && (
                        <Button variant="ghost" size="sm" onClick={() => change(i, { options: [...q.options, ""], correct: [...q.correct, false] })}><Plus aria-hidden="true" />Option</Button>
                    )}
                    <Button variant="ghost" size="sm" disabled={reading} onClick={() => change(i, { cancelled: !q.cancelled }, "key")}>
                        <Ban aria-hidden="true" />{q.cancelled ? "Rétablir la question" : "Annuler la question"}
                    </Button>
                </div>
                {/* its place in the question bank (D-65): a branch, then a theme of it (suggested, or a new one);
                    a question of the platform's bank (D-66) stays in that bank, under its branch */}
                {q.platform ? (
                    <span className="rounded-full border bg-muted px-2 py-0.5 text-xs text-muted-foreground"
                        title="Tirée de la banque de la plateforme : elle n'entre pas dans votre banque de questions, la réponse que vous lui donnez est gardée pour vos prochains tests.">
                        Banque de la plateforme{q.topic ? ` · ${q.topic}` : ""}
                    </span>
                ) : (
                <div className="flex flex-wrap items-center gap-2 text-xs text-muted-foreground">
                    <span>Classement</span>
                    <select value={q.theme?.branch ?? ""} disabled={textDisabled} aria-label="Branche"
                        onChange={(e) => change(i, { theme: e.target.value ? { branch: e.target.value, name: q.theme?.name ?? "" } : null })}
                        className={`${field} w-auto py-1`}>
                        <option value="">Non classée</option>
                        <option value="COMMUN">Commun</option>
                        <option value="SPECIALITE">Spécialité</option>
                    </select>
                    {q.theme && (
                        <input list={`themes-${q.theme.branch}`} value={q.theme.name} maxLength={80} disabled={textDisabled} aria-label="Thème"
                            onChange={(e) => change(i, { theme: { ...q.theme, name: e.target.value } })}
                            placeholder="Thème" className={`${field} w-44 py-1`} />
                    )}
                </div>
                )}
            </div>
        </article>
    );
}

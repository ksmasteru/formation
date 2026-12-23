// The question bank (DESIGN.md D-65), OWNER and ASSISTANT: every question of the formation's tests,
// once per wording, by branch and theme, with its answer when a test's key has it. A theme opens its
// questions; "Générer un test" draws from them. A second tab, apart: the platform's bank (D-66),
// questions given to every formation, by branch, with a search; the generator can add them.
//
//   summary   ← GET /api/v1/bank                     { total, answered, unclassified, themes: [{ themeId, branch, name, questions, answered }],
//                                                      platform: [{ branch, questions, answered }] }
//   questions ← GET /api/v1/bank/themes/{id}         [{ context, stem, options, correct, cancelled, examId, examTitle, copies }]
//   to classify ← GET  /api/v1/bank/unclassified         [{ examId, examTitle, questionNo, context, stem, options, correct, cancelled, topic, copies }]
//   classify    → POST /api/v1/bank/questions/classify   { examId, questionNo, branch, theme } → { questions, theme }
//   platform  ← GET /api/v1/bank/platform/{branch}   ?q=&page=&size= → { total, page, size, questions: [{ id, stem, options, correct, yours, source }] }
import { useCallback, useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { Check, ChevronDown, Database, Globe, LoaderCircle, Search, Shuffle, Tags } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { BackLink, EmptyState, ErrorBanner, ListSkeleton, PageHeader } from "../components/page";
import { Button } from "@/components/ui/button";
import { StatTile } from "../components/exam";
import { BRANCHES, BRANCH_LABEL, useThemes } from "../lib/themes";
import { letter } from "../lib/exams";
import { plural, serverMessage } from "../lib/format";
import { cn } from "@/lib/utils";

const PAGE = 50;

export default function QuestionBank() {
    const [bank, setBank] = useState(null);
    const [error, setError] = useState(null);
    const [open, setOpen] = useState(null);   // the theme shown
    const [tab, setTab] = useState("own");      // "own" or "platform" (D-66)

    const load = useCallback(() => apiClient.get("/api/v1/bank").then((r) => { setError(null); setBank(r.data); })
        .catch((e) => setError(serverMessage(e, "La banque de questions n'a pas pu être chargée."))), []);
    useEffect(() => { load(); }, [load]);

    return (
        <Layout active="tests">
            <BackLink to="/tests">Importer des tests</BackLink>
            <PageHeader page="tests" title="Banque de questions" subtitle="Toutes les questions de vos tests, une fois chacune, par branche et par thème.">
                <Button asChild><Link to="/tests/generer"><Shuffle aria-hidden="true" />Générer un test</Link></Button>
            </PageHeader>
            {bank && (
                <div className="mt-5 inline-flex max-w-full flex-wrap rounded-md border p-0.5 text-sm" role="tablist" aria-label="Banques de questions">
                    {[["own", `Vos questions · ${bank.total}`], ["platform", `Banque de la plateforme · ${(bank.platform ?? []).reduce((n, p) => n + p.questions, 0)}`]].map(([t, label]) => (
                        <button key={t} type="button" role="tab" aria-selected={tab === t} onClick={() => setTab(t)}
                            className={`rounded px-3 py-1.5 outline-none focus-visible:ring-2 focus-visible:ring-ring ${tab === t ? "bg-primary text-primary-foreground" : "text-muted-foreground hover:text-foreground"}`}>
                            {label}
                        </button>
                    ))}
                </div>
            )}
            {bank && tab === "platform" && <PlatformBank branches={bank.platform ?? []} />}
            <div className={cn("mt-6 space-y-4", bank && tab !== "own" && "hidden")}>
                {error && <ErrorBanner message={error} onRetry={load} />}
                {!bank && !error && <ListSkeleton />}
                {bank && (
                    <div className="grid grid-cols-3 gap-2 sm:max-w-xl">
                        <StatTile label="Questions" value={bank.total} />
                        <StatTile label="Avec leur réponse" value={bank.answered} />
                        <StatTile label="Non classées" value={bank.unclassified} hint={bank.unclassified ? "à classer ci-dessous" : null} />
                    </div>
                )}
                {bank?.unclassified > 0 && <ToClassify onClassified={load} />}
                {bank?.total === 0 && (
                    <EmptyState icon={<Database className="size-5" />} title="La banque est vide"
                        hint="Importez un test en choisissant sa branche : ses questions rejoignent la banque, chacune dans son thème." />
                )}
                {bank && <div className="grid grid-cols-1 gap-4 xl:grid-cols-2 xl:items-start">{BRANCHES.map((b) => {
                    const themes = bank.themes.filter((t) => t.branch === b);
                    if (themes.length === 0) return null;
                    return (
                        <section key={b}>
                            <h2 className="text-sm font-semibold text-foreground">{BRANCH_LABEL[b]} · {themes.reduce((n, t) => n + t.questions, 0)} questions</h2>
                            <ul className="mt-2 divide-y rounded-lg border bg-card">
                                {themes.map((t) => (
                                    <li key={t.themeId}>
                                        <button type="button" aria-expanded={open === t.themeId} onClick={() => setOpen(open === t.themeId ? null : t.themeId)}
                                            className="flex w-full items-center gap-3 px-4 py-3 text-left outline-none hover:bg-accent focus-visible:bg-accent">
                                            <span className="flex min-w-0 flex-1 flex-col items-start gap-0.5 sm:flex-row sm:items-center sm:gap-3">
                                                <span className="[overflow-wrap:anywhere] min-w-0 text-sm font-medium text-foreground sm:flex-1">{t.name}</span>
                                                <span className="text-xs text-muted-foreground">
                                                    <span className="font-data text-sm text-foreground">{t.questions}</span> {plural(t.questions, "question")} · {t.answered} avec réponse
                                                </span>
                                            </span>
                                            <ChevronDown className={cn("size-4 shrink-0 text-muted-foreground transition-transform", open === t.themeId && "rotate-180")} aria-hidden="true" />
                                        </button>
                                        {open === t.themeId && <ThemeQuestions themeId={t.themeId} />}
                                    </li>
                                ))}
                            </ul>
                        </section>
                    );
                })}</div>}
            </div>
        </Layout>
    );
}

// a theme's questions, answered ones first: the correct options in green, the test each comes from
function ThemeQuestions({ themeId }) {
    const [questions, setQuestions] = useState(null);
    const [error, setError] = useState(null);
    useEffect(() => {
        apiClient.get(`/api/v1/bank/themes/${themeId}`).then((r) => setQuestions(r.data))
            .catch((e) => setError(serverMessage(e, "Les questions n'ont pas pu être chargées.")));
    }, [themeId]);
    if (error) return <p className="px-4 pb-3 text-sm text-crit">{error}</p>;
    if (!questions) return <p className="px-4 pb-3 text-sm text-muted-foreground">Chargement…</p>;
    return (
        <ol className="space-y-3 border-t bg-foreground/[0.02] px-4 py-3">
            {questions.map((q, i) => (
                <li key={i} className="rounded-md border bg-card p-3 text-sm">
                    {q.context && <p className="mb-1.5 text-xs text-muted-foreground">{q.context}</p>}
                    <p className="font-medium text-foreground">{q.stem}</p>
                    <ul className="mt-1.5 space-y-0.5">
                        {q.options.map((o, j) => (
                            <li key={j} className={cn("rounded px-1.5", q.correct?.includes(letter(j)) && "bg-ok/10 font-medium text-ok")}>
                                <span className="font-data text-xs">{letter(j)}</span> {o}
                            </li>
                        ))}
                    </ul>
                    <p className="mt-1.5 text-xs text-muted-foreground">
                        {q.cancelled ? "Annulée dans son test" : q.correct ? `Réponse : ${q.correct.split("").join(", ")}` : "Pas de réponse connue"}
                        {" · "}<Link to={`/tests/${q.examId}`} className="hover:underline">{q.examTitle}</Link>
                        {q.copies > 1 && ` (et ${q.copies - 1} autre${q.copies > 2 ? "s" : ""} test${q.copies > 2 ? "s" : ""})`}
                    </p>
                </li>
            ))}
        </ol>
    );
}

// the bank's questions not classified yet (D-65), classified one by one by hand: a branch and a theme
// each (a new name creates the theme). The branch last used is the next ones' default; the label read
// in the file and the theme last used are offered in one click. 20 shown at a time
const STEP = 20;

function ToClassify({ onClassified }) {
    const [questions, setQuestions] = useState(null);
    const [error, setError] = useState(null);
    const [shown, setShown] = useState(STEP);
    const [last, setLast] = useState({ branch: "", theme: "" });
    const { themes, reload: reloadThemes } = useThemes();

    const load = useCallback(() => apiClient.get("/api/v1/bank/unclassified").then((r) => { setError(null); setQuestions(r.data); })
        .catch((e) => setError(serverMessage(e, "Les questions à classer n'ont pas pu être chargées."))), []);
    useEffect(() => { load(); }, [load]);

    const done = (q, result) => {
        setQuestions((qs) => qs.filter((x) => !(x.examId === q.examId && x.questionNo === q.questionNo)));
        setLast({ branch: result.theme.branch, theme: result.theme.name });
        reloadThemes();
        onClassified();
    };

    if (error) return <ErrorBanner message={error} onRetry={load} />;
    if (!questions || questions.length === 0) return null;
    return (
        <section aria-labelledby="to-classify">
            <h2 id="to-classify" className="flex items-center gap-2 text-sm font-semibold text-foreground">
                <Tags className="size-4 text-muted-foreground" aria-hidden="true" />
                À classer · {questions.length} {plural(questions.length, "question")}
            </h2>
            <p className="mt-0.5 text-sm text-muted-foreground">
                Donnez à chaque question sa branche et son thème (un nouveau nom crée le thème). Une question présente dans plusieurs tests est classée partout.
            </p>
            {BRANCHES.map((b) => (
                <datalist key={b} id={`bank-themes-${b}`}>{themes.filter((t) => t.branch === b).map((t) => <option key={t.id} value={t.name} />)}</datalist>
            ))}
            <ol className="mt-2 space-y-2">
                {questions.slice(0, shown).map((q) => <ClassifyQuestion key={`${q.examId}-${q.questionNo}`} q={q} last={last} onDone={done} />)}
            </ol>
            {questions.length > shown && (
                <Button variant="outline" size="sm" className="mt-2" onClick={() => setShown((n) => n + STEP)}>
                    Afficher {Math.min(STEP, questions.length - shown)} de plus
                </Button>
            )}
        </section>
    );
}

function ClassifyQuestion({ q, last, onDone }) {
    // null: the branch last used, until this one is chosen
    const [branchPick, setBranch] = useState(null);
    const [theme, setTheme] = useState("");
    const [sending, setSending] = useState(false);
    const [error, setError] = useState(null);
    const branch = branchPick ?? last.branch;
    const field = "h-8 rounded-md border bg-background px-2 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring";
    const chip = "max-w-72 truncate rounded-full border px-2 py-0.5 text-xs text-muted-foreground hover:bg-accent hover:text-foreground";

    const classify = async (e) => {
        e.preventDefault();
        setSending(true);
        setError(null);
        try {
            const { data } = await apiClient.post("/api/v1/bank/questions/classify",
                { examId: q.examId, questionNo: q.questionNo, branch, theme: theme.trim() });
            onDone(q, data);
        } catch (err) {
            setError(serverMessage(err, "La question n'a pas pu être classée."));
            setSending(false);
        }
    };

    return (
        <li className="rounded-lg border bg-card p-3 text-sm">
            <p className="text-xs text-muted-foreground">
                <Link to={`/tests/${q.examId}`} className="hover:underline">{q.examTitle}</Link> · question {q.questionNo}
                {q.copies > 1 && ` · dans ${q.copies} tests`}
            </p>
            {q.context && <p className="mt-1.5 text-xs text-muted-foreground">{q.context}</p>}
            <p className="mt-1 font-medium text-foreground">{q.stem}</p>
            <ul className="mt-1.5 space-y-0.5">
                {q.options.map((o, j) => (
                    <li key={j} className={cn("rounded px-1.5", q.correct?.includes(letter(j)) && "bg-ok/10 font-medium text-ok")}>
                        <span className="font-data text-xs">{letter(j)}</span> {o}
                    </li>
                ))}
            </ul>
            <form onSubmit={classify} className="mt-2.5 flex flex-wrap items-center gap-2 border-t pt-2.5">
                <select value={branch} onChange={(e) => setBranch(e.target.value)} required aria-label="Branche" className={field}>
                    <option value="">Branche…</option>
                    {BRANCHES.map((b) => <option key={b} value={b}>{BRANCH_LABEL[b]}</option>)}
                </select>
                <input value={theme} onChange={(e) => setTheme(e.target.value)} required maxLength={80} aria-label="Thème"
                    list={branch ? `bank-themes-${branch}` : undefined} placeholder="Thème" className={`${field} min-w-40 flex-1 sm:max-w-xs`} />
                <Button type="submit" size="sm" disabled={!branch || !theme.trim() || sending}>
                    {sending ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Check aria-hidden="true" />}Classer
                </Button>
                {q.topic && q.topic !== theme && (
                    <button type="button" onClick={() => setTheme(q.topic)} className={chip} title={q.topic}>Titre du fichier : {q.topic}</button>
                )}
                {last.theme && last.theme !== q.topic && last.theme !== theme && (
                    <button type="button" onClick={() => { setBranch(last.branch); setTheme(last.theme); }} className={chip}
                        title={`${BRANCH_LABEL[last.branch]} · ${last.theme}`}>
                        Comme la précédente : {last.theme}
                    </button>
                )}
            </form>
            {error && <p className="mt-1.5 text-xs text-crit">{error}</p>}
        </li>
    );
}

// the platform's bank (D-66): questions given to every formation, apart from its own; by branch, a
// branch opening a search and its questions, 50 at a time
function PlatformBank({ branches }) {
    const [open, setOpen] = useState(null);
    return (
        <div className="mt-6 space-y-4">
            <p className="max-w-3xl text-sm text-muted-foreground">
                Des questions de concours fournies par la plateforme à toutes les formations. Elles ne se mélangent pas à votre banque :
                « Générer un test » peut en ajouter aux vôtres. La réponse que vous donnez à l'une d'elles dans un test est gardée pour votre formation.
            </p>
            <ul className="divide-y rounded-lg border bg-card">
                {BRANCHES.map((b) => {
                    const p = branches.find((x) => x.branch === b) ?? { questions: 0, answered: 0 };
                    return (
                        <li key={b}>
                            <button type="button" aria-expanded={open === b} disabled={p.questions === 0} onClick={() => setOpen(open === b ? null : b)}
                                className="flex w-full items-center gap-3 px-4 py-3 text-left outline-none hover:bg-accent focus-visible:bg-accent disabled:opacity-50">
                                <Globe className="size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
                                <span className="flex min-w-0 flex-1 flex-col items-start gap-0.5 sm:flex-row sm:items-center sm:gap-3">
                                    <span className="[overflow-wrap:anywhere] min-w-0 text-sm font-medium text-foreground sm:flex-1">{BRANCH_LABEL[b]}</span>
                                    <span className="text-xs text-muted-foreground">
                                        <span className="font-data text-sm text-foreground">{p.questions}</span> {plural(p.questions, "question")} · {p.answered} avec réponse
                                    </span>
                                </span>
                                <ChevronDown className={cn("size-4 shrink-0 text-muted-foreground transition-transform", open === b && "rotate-180")} aria-hidden="true" />
                            </button>
                            {open === b && <PlatformQuestions branch={b} />}
                        </li>
                    );
                })}
            </ul>
        </div>
    );
}

function PlatformQuestions({ branch }) {
    const [search, setSearch] = useState("");
    const [query, setQuery] = useState("");     // the search sent
    const [result, setResult] = useState(null); // { total, questions } of the pages loaded
    const [error, setError] = useState(null);
    const [loading, setLoading] = useState(false);

    // loading: set by the "more" button; the first page shows "Chargement…" until it comes
    const fetchPage = useCallback((q, page) => apiClient.get(`/api/v1/bank/platform/${branch}`, { params: { q: q || undefined, page, size: PAGE } })
            .then((r) => {
                setError(null);
                setResult((prev) => ({ total: r.data.total, page, questions: page === 0 ? r.data.questions : [...(prev?.questions ?? []), ...r.data.questions] }));
            })
            .catch((e) => setError(serverMessage(e, "Les questions n'ont pas pu être chargées.")))
            .finally(() => setLoading(false)), [branch]);
    useEffect(() => { fetchPage(query, 0); }, [fetchPage, query]);

    return (
        <div className="space-y-3 border-t bg-foreground/[0.02] px-4 py-3">
            <form role="search" onSubmit={(e) => { e.preventDefault(); setQuery(search.trim()); }} className="flex max-w-md items-center gap-2">
                <input value={search} onChange={(e) => setSearch(e.target.value)} placeholder="Chercher un mot, une source…" aria-label="Chercher dans la banque de la plateforme"
                    className="h-8 min-w-0 flex-1 rounded-md border bg-background px-2 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring" />
                <Button type="submit" size="sm" variant="outline"><Search aria-hidden="true" />Chercher</Button>
            </form>
            {error && <p className="text-sm text-crit">{error}</p>}
            {!result && !error && <p className="text-sm text-muted-foreground">Chargement…</p>}
            {result && (
                <>
                    <p className="text-xs text-muted-foreground">
                        {result.total} {plural(result.total, "question")}{query && ` pour « ${query} »`}
                    </p>
                    <ol className="space-y-3">
                        {result.questions.map((q) => (
                            <li key={q.id} className="rounded-md border bg-card p-3 text-sm">
                                <p className="font-medium text-foreground">{q.stem}</p>
                                <ul className="mt-1.5 space-y-0.5">
                                    {q.options.map((o, j) => (
                                        <li key={j} className={cn("rounded px-1.5", q.correct?.includes(letter(j)) && "bg-ok/10 font-medium text-ok")}>
                                            <span className="font-data text-xs">{letter(j)}</span> {o}
                                        </li>
                                    ))}
                                </ul>
                                <p className="mt-1.5 text-xs text-muted-foreground">
                                    {q.correct ? `Réponse : ${q.correct.split("").join(", ")}${q.yours ? " (la vôtre)" : ""}` : "Pas de réponse connue"}
                                    {q.source && ` · ${q.source}`}
                                </p>
                            </li>
                        ))}
                    </ol>
                    {result.questions.length < result.total && (
                        <Button variant="outline" size="sm" disabled={loading} onClick={() => { setLoading(true); fetchPage(query, result.page + 1); }}>
                            Afficher {Math.min(PAGE, result.total - result.questions.length)} de plus
                        </Button>
                    )}
                </>
            )}
        </div>
    );
}

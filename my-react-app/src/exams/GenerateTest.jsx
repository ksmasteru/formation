// "Générer un test" (DESIGN.md D-65, D-66), OWNER and ASSISTANT: questions drawn at random from the
// bank's themes, by default only those whose answer is known. Two ways: "Par thème" (so many of each
// theme, each theme's questions together; each branch's total shown) or "Mélange" (in each branch,
// the themes ticked and a number of questions for that branch: drawn from them together, mixed, each
// branch's questions together). On request, questions that don't come from the
// trainer's tests join them: the platform's bank, by branch. The result is a draft test, with its
// key and a PDF in the standard format, opened for checking and publishing.
//
//   bank     ← GET  /api/v1/bank            { themes: [{ themeId, branch, name, questions, answered }],
//                                              platform: [{ branch, questions, answered }] }
//   generate → POST /api/v1/bank/generate   { title, answeredOnly, picks: [{ themeId, count }], platformPicks: [{ branch, count }] }
//                                            or { title, answeredOnly, mixed: { branches: [{ branch, themeIds, platform, count }] } } → the draft
import { useCallback, useEffect, useState } from "react";
import { useNavigate } from "react-router-dom";
import { Globe, LoaderCircle, Shuffle } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { BackLink, ErrorBanner, ListSkeleton, PageHeader } from "../components/page";
import { Button } from "@/components/ui/button";
import { BRANCHES, BRANCH_LABEL } from "../lib/themes";
import { plural, serverMessage } from "../lib/format";

const countField = "h-8 w-20 rounded-md border bg-background px-2 text-right font-data text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring";

export default function GenerateTest() {
    const navigate = useNavigate();
    const [bank, setBank] = useState(null);
    const [error, setError] = useState(null);
    const [title, setTitle] = useState("");
    const [answeredOnly, setAnsweredOnly] = useState(true);
    const [counts, setCounts] = useState({});
    // "perTheme" or "mixed"; in a mix, the themes ticked and how many questions in each branch
    const [mode, setMode] = useState("perTheme");
    const [mixedIds, setMixedIds] = useState([]);
    const [mixedCounts, setMixedCounts] = useState({});
    // the platform's bank (D-66): offered on request; per branch, a count (per theme) or a tick (mix)
    const [withPlatform, setWithPlatform] = useState(false);
    const [platformCounts, setPlatformCounts] = useState({});
    const [platformBranches, setPlatformBranches] = useState([]);
    const [sending, setSending] = useState(false);

    const load = useCallback(() => apiClient.get("/api/v1/bank").then((r) => { setError(null); setBank(r.data); })
        .catch((e) => setError(serverMessage(e, "La banque de questions n'a pas pu être chargée."))), []);
    useEffect(() => { load(); }, [load]);

    const available = (t) => (answeredOnly ? t.answered : t.questions);
    const platformOf = (b) => bank?.platform?.find((p) => p.branch === b) ?? { branch: b, questions: 0, answered: 0 };
    const platformTotal = (bank?.platform ?? []).reduce((n, p) => n + p.questions, 0);

    const picks = (bank?.themes ?? []).filter((t) => (counts[t.themeId] ?? 0) > 0)
        .map((t) => ({ themeId: t.themeId, count: Math.min(counts[t.themeId], available(t)) }));
    const platformPicks = withPlatform ? BRANCHES.filter((b) => (platformCounts[b] ?? 0) > 0 && available(platformOf(b)) > 0)
        .map((b) => ({ branch: b, count: Math.min(platformCounts[b], available(platformOf(b))) })) : [];
    const mixedBranches = withPlatform ? platformBranches.filter((b) => available(platformOf(b)) > 0) : [];
    // a mix, per branch: the themes ticked in it (and its platform row), as many as they have together,
    // and the number asked for that branch (10 until changed)
    const tickedIn = (b) => (bank?.themes ?? []).filter((t) => t.branch === b && mixedIds.includes(t.themeId) && available(t) > 0);
    const poolOf = (b) => tickedIn(b).reduce((n, t) => n + available(t), 0) + (mixedBranches.includes(b) ? available(platformOf(b)) : 0);
    const countOf = (b) => Math.min(mixedCounts[b] ?? 10, poolOf(b));
    const mixes = BRANCHES.filter((b) => countOf(b) > 0)
        .map((b) => ({ branch: b, themeIds: tickedIn(b).map((t) => t.themeId), platform: mixedBranches.includes(b), count: countOf(b) }));
    // per theme: each branch's total
    const branchTotal = (b) => picks.filter((p) => bank.themes.find((t) => t.themeId === p.themeId)?.branch === b).reduce((n, p) => n + p.count, 0)
        + (platformPicks.find((p) => p.branch === b)?.count ?? 0);
    const totals = mode === "perTheme" ? BRANCHES.map((b) => [b, bank ? branchTotal(b) : 0]) : mixes.map((m) => [m.branch, m.count]);
    const total = totals.reduce((n, [, c]) => n + c, 0);
    const fromPlatform = mode === "perTheme" ? platformPicks.length > 0 : mixes.some((m) => m.platform);

    const toggle = (id) => setMixedIds((ids) => (ids.includes(id) ? ids.filter((x) => x !== id) : [...ids, id]));
    const toggleBranch = (b) => setPlatformBranches((bs) => (bs.includes(b) ? bs.filter((x) => x !== b) : [...bs, b]));
    const toggleAll = (b, themes, all) => {
        setMixedIds((ids) => (all ? ids.filter((id) => !themes.some((t) => t.themeId === id))
            : [...new Set([...ids, ...themes.filter((t) => available(t) > 0).map((t) => t.themeId)])]));
        if (withPlatform && available(platformOf(b)) > 0)
            setPlatformBranches((bs) => (all ? bs.filter((x) => x !== b) : [...new Set([...bs, b])]));
    };

    const generate = async (e) => {
        e.preventDefault();
        setSending(true);
        setError(null);
        try {
            const body = mode === "perTheme" ? { title: title.trim(), answeredOnly, picks, platformPicks }
                : { title: title.trim(), answeredOnly, mixed: { branches: mixes } };
            const { data } = await apiClient.post("/api/v1/bank/generate", body);
            navigate(`/tests/${data.id}`);
        } catch (err) {
            setError(serverMessage(err, "Le test n'a pas pu être généré."));
            setSending(false);
        }
    };

    // the branch's row of the platform's bank, under the trainer's own themes
    const platformRow = (b) => {
        const p = platformOf(b);
        const n = available(p);
        const label = (
            <span className="flex min-w-0 flex-1 items-center gap-2 text-sm text-foreground">
                <Globe className="size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
                <span className="truncate">Banque de la plateforme</span>
            </span>
        );
        const hint = answeredOnly && p.questions > 0 && p.answered < p.questions && (
            <p className="px-4 pb-2.5 text-xs text-muted-foreground">
                {p.answered === 0 ? "Ces questions n'ont pas encore de réponse." : `${p.questions - p.answered} de ces questions n'ont pas encore de réponse.`}{" "}
                <button type="button" onClick={() => setAnsweredOnly(false)} className="font-medium text-primary hover:underline">Les inclure aussi</button>
                {" "}: vous ajouterez leurs réponses en vérifiant le test, et elles seront gardées pour les prochains.
            </p>
        );
        return (
            <li key={`platform-${b}`} className="bg-foreground/[0.02]">
                {mode === "perTheme" ? (
                    <div className="flex items-center gap-3 px-4 py-2.5">
                        {label}
                        <span className="text-xs text-muted-foreground">{n} {plural(n, "disponible")}</span>
                        <input type="number" min={0} max={n} value={platformCounts[b] ?? 0} disabled={n === 0}
                            onChange={(e) => setPlatformCounts((c) => ({ ...c, [b]: Math.max(0, Math.min(n, Number(e.target.value) || 0)) }))}
                            aria-label={`Questions de la banque de la plateforme, ${BRANCH_LABEL[b]}`} className={countField} />
                    </div>
                ) : (
                    <label className={`flex items-center gap-3 px-4 py-2.5 ${n === 0 ? "opacity-50" : "cursor-pointer hover:bg-accent"}`}>
                        <input type="checkbox" className="size-4 accent-primary" checked={platformBranches.includes(b)} disabled={n === 0}
                            onChange={() => toggleBranch(b)} />
                        {label}
                        <span className="text-xs text-muted-foreground">{n} {plural(n, "disponible")}</span>
                    </label>
                )}
                {hint}
            </li>
        );
    };

    return (
        <Layout active="tests">
            <BackLink to="/tests/banque">Banque de questions</BackLink>
            <PageHeader page="tests" title="Générer un test" subtitle="Des questions tirées au hasard dans vos thèmes, dans un brouillon à vérifier avant de le publier." />
            {!bank && !error && <div className="mt-6"><ListSkeleton /></div>}
            {error && <div className="mt-6"><ErrorBanner message={error} /></div>}
            {bank && (
                <form onSubmit={generate} className="mt-6 space-y-5">
                    <div className="grid grid-cols-1 gap-3 rounded-lg border bg-card p-4 sm:grid-cols-[1fr_auto] sm:items-end">
                        <label className="block text-sm">
                            <span className="text-muted-foreground">Titre du test</span>
                            <input value={title} onChange={(e) => setTitle(e.target.value)} required maxLength={200} placeholder="Révision pharmacologie et législation"
                                className="mt-1 h-9 w-full rounded-md border bg-background px-3 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring" />
                        </label>
                        <label className="flex items-center gap-2 text-sm text-foreground">
                            <input type="checkbox" className="size-4 accent-primary" checked={answeredOnly} onChange={(e) => setAnsweredOnly(e.target.checked)} />
                            Seulement les questions avec leur réponse
                        </label>
                    </div>

                    <div className="flex flex-wrap items-center gap-3">
                        <div className="inline-flex rounded-md border p-0.5 text-sm" role="group" aria-label="Façon de choisir les questions">
                            {[["perTheme", "Par thème"], ["mixed", "Mélange de thèmes"]].map(([m, label]) => (
                                <button key={m} type="button" aria-pressed={mode === m} onClick={() => setMode(m)}
                                    className={`rounded px-3 py-1.5 outline-none focus-visible:ring-2 focus-visible:ring-ring ${mode === m ? "bg-primary text-primary-foreground" : "text-muted-foreground hover:text-foreground"}`}>
                                    {label}
                                </button>
                            ))}
                        </div>
                        <p className="text-sm text-muted-foreground">
                            {mode === "perTheme" ? "Un nombre de questions pour chaque thème : les questions d'un thème restent ensemble."
                                : "Dans chaque branche, cochez les thèmes et indiquez son nombre de questions : elles sont tirées parmi les thèmes cochés, et mélangées."}
                        </p>
                    </div>

                    {platformTotal > 0 && (
                        <label className="flex cursor-pointer items-start gap-3 rounded-lg border bg-card p-4 text-sm">
                            <input type="checkbox" className="mt-0.5 size-4 accent-primary" checked={withPlatform} onChange={(e) => setWithPlatform(e.target.checked)} />
                            <span>
                                <span className="font-medium text-foreground">Utiliser aussi d'autres questions, qui ne viennent pas de vos tests</span>
                                <span className="mt-0.5 block text-muted-foreground">
                                    La banque de la plateforme : {platformTotal} questions de concours, par branche, à tirer avec les vôtres.
                                    Elles restent à part de votre banque de questions.
                                </span>
                            </span>
                        </label>
                    )}

                    {bank.themes.length === 0 && !withPlatform && <p className="text-sm text-muted-foreground">La banque n'a pas encore de question classée par thème.</p>}
                    <div className="grid grid-cols-1 gap-5 xl:grid-cols-2 xl:items-start">{BRANCHES.map((b) => {
                        const themes = bank.themes.filter((t) => t.branch === b);
                        const showPlatform = withPlatform && platformOf(b).questions > 0;
                        if (themes.length === 0 && !showPlatform) return null;
                        const all = themes.filter((t) => available(t) > 0).every((t) => mixedIds.includes(t.themeId))
                            && (!showPlatform || available(platformOf(b)) === 0 || platformBranches.includes(b));
                        return (
                            <section key={b}>
                                <div className="flex items-center justify-between gap-2">
                                    <h2 className="text-sm font-semibold text-foreground">
                                        {BRANCH_LABEL[b]}
                                        {mode === "perTheme" && branchTotal(b) > 0 && <span className="font-normal text-muted-foreground"> · {branchTotal(b)} {plural(branchTotal(b), "question")}</span>}
                                    </h2>
                                    {mode === "mixed" && (
                                        <button type="button" onClick={() => toggleAll(b, themes, all)} className="text-xs font-medium text-primary hover:underline">
                                            {all ? "Tout décocher" : "Tout cocher"}
                                        </button>
                                    )}
                                </div>
                                <ul className="mt-2 divide-y rounded-lg border bg-card">
                                    {themes.map((t) => (mode === "mixed" ? (
                                        <li key={t.themeId}>
                                            <label className={`flex items-center gap-3 px-4 py-2.5 ${available(t) === 0 ? "opacity-50" : "cursor-pointer hover:bg-accent"}`}>
                                                <input type="checkbox" className="size-4 accent-primary" checked={mixedIds.includes(t.themeId)}
                                                    disabled={available(t) === 0} onChange={() => toggle(t.themeId)} />
                                                <span className="flex min-w-0 flex-1 flex-col items-start gap-0.5 sm:flex-row sm:items-center sm:gap-3">
                                                    <span className="[overflow-wrap:anywhere] min-w-0 text-sm text-foreground sm:flex-1">{t.name}</span>
                                                    <span className="text-xs text-muted-foreground">{available(t)} {plural(available(t), "disponible")}</span>
                                                </span>
                                            </label>
                                        </li>
                                    ) : (
                                        <li key={t.themeId} className="flex items-center gap-3 px-4 py-2.5">
                                            <span className="flex min-w-0 flex-1 flex-col items-start gap-0.5 sm:flex-row sm:items-center sm:gap-3">
                                                <span className="[overflow-wrap:anywhere] min-w-0 text-sm text-foreground sm:flex-1">{t.name}</span>
                                                <span className="text-xs text-muted-foreground">{available(t)} {plural(available(t), "disponible")}</span>
                                            </span>
                                            <input type="number" min={0} max={available(t)} value={counts[t.themeId] ?? 0} disabled={available(t) === 0}
                                                onChange={(e) => setCounts((c) => ({ ...c, [t.themeId]: Math.max(0, Math.min(available(t), Number(e.target.value) || 0)) }))}
                                                aria-label={`Questions de ${t.name}`} className={countField} />
                                        </li>
                                    )))}
                                    {showPlatform && platformRow(b)}
                                </ul>
                                {/* a mix: the number of questions of this branch, drawn from what is ticked in it */}
                                {mode === "mixed" && (poolOf(b) > 0 ? (
                                    <label className="mt-2 flex flex-wrap items-center gap-3 rounded-lg border border-primary/30 bg-primary/5 px-4 py-2.5 text-sm">
                                        <span className="font-medium text-foreground">Questions en {BRANCH_LABEL[b]}</span>
                                        <input type="number" min={0} max={poolOf(b)} value={countOf(b)}
                                            onChange={(e) => setMixedCounts((c) => ({ ...c, [b]: Math.max(0, Math.min(poolOf(b), Number(e.target.value) || 0)) }))}
                                            aria-label={`Nombre de questions en ${BRANCH_LABEL[b]}`} className={countField} />
                                        <span className="text-muted-foreground">sur {poolOf(b)} {plural(poolOf(b), "disponible")}, tirées au hasard et mélangées</span>
                                    </label>
                                ) : (
                                    <p className="mt-1.5 text-xs text-muted-foreground">Cochez des thèmes pour tirer des questions en {BRANCH_LABEL[b]}.</p>
                                ))}
                            </section>
                        );
                    })}</div>

                    <div className="sticky-actions flex flex-wrap items-center justify-end gap-3 rounded-lg border bg-background/95 p-2 shadow-md backdrop-blur">
                        <span className="mr-auto px-1 text-sm text-foreground">
                            {total} {plural(total, "question")}
                            {totals.filter(([, c]) => c > 0).map(([b, c]) => ` · ${BRANCH_LABEL[b]} ${c}`).join("")}
                            {fromPlatform && " · avec la banque de la plateforme"}
                        </span>
                        <Button type="submit" disabled={sending || !title.trim() || total === 0 || total > 200}>
                            {sending ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Shuffle aria-hidden="true" />}Générer le test
                        </Button>
                    </div>
                </form>
            )}
        </Layout>
    );
}

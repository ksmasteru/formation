// The "Cours" tab (DESIGN.md D-61, D-62): PDFs to download, under a branch (Commun, Spécialité) and a
// theme. OWNER and ASSISTANT upload them (a new theme is created as they type it, then suggested) and
// delete them; everyone lists and downloads them (no viewer, never in the Q&A).
//
//   list     ← GET    /api/v1/courses            [{ id, title, theme: { id, branch, name }, fileName, size, createdAt }]
//   upload   → POST   /api/v1/courses            multipart: title, branch, theme, file
//   file     ← GET    /api/v1/courses/{id}/file  (a download)
//   delete   → DELETE /api/v1/courses/{id}
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { BookOpen, Download, FileUp, LoaderCircle, Trash2 } from "lucide-react";
import Layout from "./Layout";
import { apiClient } from "./apiClient";
import { useAuth } from "./AuthContext";
import { EmptyState, ErrorBanner, ListSkeleton, Notice, PageHeader } from "@/components/page";
import { Button } from "@/components/ui/button";
import { BranchThemeFields } from "./components/themes";
import { BRANCHES, BRANCH_LABEL, useThemes } from "./lib/themes";
import { date, download } from "./lib/exams";
import { plural, serverMessage } from "./lib/format";
import { cn } from "@/lib/utils";

const size = (bytes) => (bytes < 1024 * 1024 ? `${Math.max(1, Math.round(bytes / 1024))} Ko` : `${(bytes / 1024 / 1024).toFixed(1).replace(".", ",")} Mo`);

export default function Courses() {
    const { user } = useAuth();
    const staff = user?.role === "OWNER" || user?.role === "ASSISTANT";
    const [courses, setCourses] = useState(null);
    const [error, setError] = useState(null);
    const [notice, setNotice] = useState(null);
    const [branch, setBranch] = useState("ALL");
    const [themeId, setThemeId] = useState("ALL");

    const load = useCallback(() => apiClient.get("/api/v1/courses").then((r) => { setError(null); setCourses(r.data); })
        .catch((e) => setError(serverMessage(e, "Les cours n'ont pas pu être chargés."))), []);
    useEffect(() => { load(); }, [load]);

    // the themes that have courses, for the filter
    const themesInUse = useMemo(() => {
        const seen = new Map();
        (courses ?? []).forEach((c) => c.theme && seen.set(c.theme.id, c.theme));
        return [...seen.values()].filter((t) => branch === "ALL" || t.branch === branch).sort((a, b) => a.name.localeCompare(b.name, "fr"));
    }, [courses, branch]);

    // branch → theme → courses, for the shown ones
    const groups = useMemo(() => {
        const shown = (courses ?? []).filter((c) => (branch === "ALL" || c.theme?.branch === branch) && (themeId === "ALL" || c.theme?.id === themeId));
        return BRANCHES.map((b) => {
            const byTheme = new Map();
            shown.filter((c) => c.theme?.branch === b).forEach((c) => {
                if (!byTheme.has(c.theme.id)) byTheme.set(c.theme.id, { theme: c.theme, courses: [] });
                byTheme.get(c.theme.id).courses.push(c);
            });
            return { branch: b, themes: [...byTheme.values()].sort((x, y) => x.theme.name.localeCompare(y.theme.name, "fr")) };
        }).filter((g) => g.themes.length > 0);
    }, [courses, branch, themeId]);

    const remove = async (c) => {
        if (!window.confirm(`Supprimer le cours « ${c.title} » ? Les étudiants ne pourront plus le télécharger.`)) return;
        try {
            await apiClient.delete(`/api/v1/courses/${c.id}`);
            setNotice(`« ${c.title} » a été supprimé.`);
            load();
        } catch (e) {
            setError(serverMessage(e, "Le cours n'a pas pu être supprimé."));
        }
    };

    return (
        <Layout active="courses" wide>
            <PageHeader title="Cours" subtitle={staff ? "Vos cours en PDF, classés par branche et par thème : les étudiants les téléchargent."
                : "Les cours de votre formation, par branche et par thème : téléchargez-les."} />
            {staff && <UploadCourse onUploaded={(c) => { setNotice(`« ${c.title} » est en ligne : les étudiants ont été prévenus.`); load(); }} />}

            <div className="mt-6 space-y-3">
                {error && <ErrorBanner message={error} onRetry={load} />}
                {notice && <Notice>{notice}</Notice>}
                {!courses && !error && <ListSkeleton />}
                {courses?.length === 0 && (
                    <EmptyState icon={<BookOpen className="size-5" />} title="Aucun cours"
                        hint={staff ? "Importez le premier avec le formulaire ci-dessus." : "Votre formateur n'a pas encore mis de cours en ligne."} />
                )}
                {courses?.length > 0 && (
                    <div className="flex flex-wrap items-center gap-3">
                        <div className="inline-flex rounded-md border p-0.5 text-sm" role="group" aria-label="Branche">
                            {["ALL", ...BRANCHES].map((b) => (
                                <button key={b} type="button" aria-pressed={branch === b} onClick={() => { setBranch(b); setThemeId("ALL"); }}
                                    className={cn("rounded px-3 py-1 outline-none focus-visible:ring-2 focus-visible:ring-ring",
                                        branch === b ? "bg-primary text-primary-foreground" : "text-muted-foreground hover:text-foreground")}>
                                    {b === "ALL" ? "Tout" : BRANCH_LABEL[b]}
                                </button>
                            ))}
                        </div>
                        {themesInUse.length > 1 && (
                            <select value={themeId} onChange={(e) => setThemeId(e.target.value)} aria-label="Thème"
                                className="h-9 rounded-md border bg-background px-3 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring">
                                <option value="ALL">Tous les thèmes</option>
                                {themesInUse.map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}
                            </select>
                        )}
                    </div>
                )}
                {groups.map((g) => (
                    <section key={g.branch} className="pt-2">
                        <h2 className="text-sm font-semibold text-foreground">{BRANCH_LABEL[g.branch]}</h2>
                        {g.themes.map(({ theme, courses: list }) => (
                            <div key={theme.id} className="mt-2">
                                <p className="text-xs font-medium uppercase tracking-wide text-muted-foreground">{theme.name} · {list.length}</p>
                                <ul className="mt-1.5 divide-y rounded-lg border bg-card">
                                    {list.map((c) => (
                                        <li key={c.id} className="flex items-center gap-3 px-4 py-3">
                                            <div className="min-w-0 flex-1">
                                                <p className="truncate text-sm font-medium text-foreground">{c.title}</p>
                                                <p className="truncate text-xs text-muted-foreground">{c.fileName} · {size(c.size)} · {date(c.createdAt)}</p>
                                            </div>
                                            <Button variant="outline" size="sm" onClick={() => download(`/api/v1/courses/${c.id}/file`, c.fileName ?? `${c.title}.pdf`)}>
                                                <Download aria-hidden="true" /><span className="max-sm:sr-only">Télécharger</span>
                                            </Button>
                                            {staff && (
                                                <Button variant="ghost" size="icon-sm" aria-label={`Supprimer ${c.title}`} onClick={() => remove(c)}><Trash2 /></Button>
                                            )}
                                        </li>
                                    ))}
                                </ul>
                            </div>
                        ))}
                    </section>
                ))}
                {courses?.length > 0 && groups.length === 0 && <p className="text-sm text-muted-foreground">Aucun cours dans ce filtre.</p>}
            </div>
        </Layout>
    );
}

// a PDF, its title, its branch and its theme (suggested from the ones used before, or a new one)
function UploadCourse({ onUploaded }) {
    const { themes, reload } = useThemes();
    const [title, setTitle] = useState("");
    const [branch, setBranch] = useState("COMMUN");
    const [theme, setTheme] = useState("");
    const [file, setFile] = useState(null);
    const [sending, setSending] = useState(false);
    const [error, setError] = useState(null);
    const input = useRef(null);

    const submit = async (e) => {
        e.preventDefault();
        setSending(true);
        setError(null);
        const form = new FormData();
        form.append("title", title.trim());
        form.append("branch", branch);
        form.append("theme", theme.trim());
        form.append("file", file);
        try {
            const { data } = await apiClient.post("/api/v1/courses", form);
            setTitle(""); setTheme(""); setFile(null);
            reload();
            onUploaded(data);
        } catch (err) {
            setError(serverMessage(err, "Le cours n'a pas pu être importé."));
        } finally {
            setSending(false);
        }
    };

    return (
        <form onSubmit={submit} className="mt-6 space-y-3 rounded-lg border bg-card p-4">
            <label className="block text-sm">
                <span className="text-muted-foreground">Titre du cours</span>
                <input value={title} onChange={(e) => setTitle(e.target.value)} required maxLength={200} placeholder="Les antivitamines K"
                    className="mt-1 h-9 w-full rounded-md border bg-background px-3 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring" />
            </label>
            <BranchThemeFields branch={branch} onBranch={setBranch} theme={theme} onTheme={setTheme} themes={themes} />
            <div className="flex flex-wrap items-center gap-2">
                <input ref={input} type="file" accept=".pdf,application/pdf" className="sr-only"
                    onChange={(e) => { setFile(e.target.files?.[0] ?? null); e.target.value = ""; }} />
                <Button type="button" variant="outline" onClick={() => input.current?.click()}><FileUp aria-hidden="true" />{file ? file.name : "Choisir le PDF"}</Button>
                <Button type="submit" disabled={sending || !title.trim() || !theme.trim() || !file}>
                    {sending && <LoaderCircle className="animate-spin" aria-hidden="true" />}Importer le cours
                </Button>
                <span className="text-xs text-muted-foreground">PDF uniquement. Les étudiants le téléchargent ; il n'est pas affiché dans l'application.</span>
            </div>
            {error && <p role="alert" className="rounded-sm border border-crit/30 bg-crit/10 px-3 py-2 text-sm text-crit">{error}</p>}
            {themes.length > 0 && (
                <p className="text-xs text-muted-foreground">
                    {themes.length} {plural(themes.length, "thème")} déjà {plural(themes.length, "utilisé")} : {BRANCHES.map((b) =>
                        `${BRANCH_LABEL[b]} ${themes.filter((t) => t.branch === b).length}`).join(", ")}.
                </p>
            )}
        </form>
    );
}

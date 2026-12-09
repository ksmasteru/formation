// The Annonces page (DESIGN.md D-63): the formation's announcements, newest first. OWNER and ASSISTANT
// write them (everyone else is told through the bell) and delete them; everyone reads them. Students
// reach it from the bell, staff from the sidebar.
//
//   list   ← GET    /api/v1/announcements        [{ id, title, body, author, createdAt }]
//   post   → POST   /api/v1/announcements        { title, body }
//   delete → DELETE /api/v1/announcements/{id}
import { useCallback, useEffect, useState } from "react";
import { LoaderCircle, Megaphone, Send, Trash2 } from "lucide-react";
import Layout from "./Layout";
import { apiClient } from "./apiClient";
import { useAuth } from "./AuthContext";
import { EmptyState, ErrorBanner, ListSkeleton, Notice, PageHeader } from "@/components/page";
import { Button } from "@/components/ui/button";
import { dateTime } from "./lib/exams";
import { serverMessage } from "./lib/format";

const field = "mt-1 w-full rounded-md border bg-background px-3 py-2 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring";

export default function Announcements() {
    const { user } = useAuth();
    const staff = user?.role === "OWNER" || user?.role === "ASSISTANT";
    const [items, setItems] = useState(null);
    const [error, setError] = useState(null);
    const [notice, setNotice] = useState(null);

    const load = useCallback(() => apiClient.get("/api/v1/announcements").then((r) => { setError(null); setItems(r.data); })
        .catch((e) => setError(serverMessage(e, "Les annonces n'ont pas pu être chargées."))), []);
    useEffect(() => { load(); }, [load]);

    const remove = async (a) => {
        if (!window.confirm(`Supprimer l'annonce « ${a.title} » ? Elle disparaîtra aussi des notifications.`)) return;
        try {
            await apiClient.delete(`/api/v1/announcements/${a.id}`);
            setNotice("Annonce supprimée.");
            load();
        } catch (e) {
            setError(serverMessage(e, "L'annonce n'a pas pu être supprimée."));
        }
    };

    return (
        <Layout active="announcements">
            <PageHeader title="Annonces" subtitle={staff ? "Un message à toute la formation : chacun le reçoit dans ses notifications."
                : "Les messages de votre formateur à toute la formation."} />
            {staff && <NewAnnouncement onPosted={() => { setNotice("Annonce publiée : toute la formation a été prévenue."); load(); }} />}
            <div className="mt-6 space-y-3">
                {error && <ErrorBanner message={error} onRetry={load} />}
                {notice && <Notice>{notice}</Notice>}
                {!items && !error && <ListSkeleton />}
                {items?.length === 0 && (
                    <EmptyState icon={<Megaphone className="size-5" />} title="Aucune annonce"
                        hint={staff ? "Écrivez la première avec le formulaire ci-dessus." : "Votre formateur n'a encore rien annoncé."} />
                )}
                {items?.map((a) => (
                    <article key={a.id} className="rounded-lg border bg-card p-4">
                        <header className="flex items-start justify-between gap-3">
                            <div className="min-w-0">
                                <h2 className="font-semibold text-foreground">{a.title}</h2>
                                <p className="mt-0.5 text-xs text-muted-foreground">{a.author ? `${a.author} · ` : ""}{dateTime(a.createdAt)}</p>
                            </div>
                            {staff && <Button variant="ghost" size="icon-sm" aria-label={`Supprimer ${a.title}`} onClick={() => remove(a)}><Trash2 /></Button>}
                        </header>
                        <p className="mt-2 whitespace-pre-line text-sm leading-relaxed text-foreground">{a.body}</p>
                    </article>
                ))}
            </div>
        </Layout>
    );
}

function NewAnnouncement({ onPosted }) {
    const [title, setTitle] = useState("");
    const [body, setBody] = useState("");
    const [sending, setSending] = useState(false);
    const [error, setError] = useState(null);

    const submit = async (e) => {
        e.preventDefault();
        if (!window.confirm("Publier cette annonce ? Toute la formation la recevra dans ses notifications.")) return;
        setSending(true);
        setError(null);
        try {
            await apiClient.post("/api/v1/announcements", { title: title.trim(), body: body.trim() });
            setTitle("");
            setBody("");
            onPosted();
        } catch (err) {
            const fields = err.response?.data?.errors;
            setError(fields ? Object.values(fields).join(" ") : serverMessage(err, "L'annonce n'a pas pu être publiée."));
        } finally {
            setSending(false);
        }
    };

    return (
        <form onSubmit={submit} className="mt-6 space-y-3 rounded-lg border bg-card p-4">
            <label className="block text-sm">
                <span className="text-muted-foreground">Titre</span>
                <input value={title} onChange={(e) => setTitle(e.target.value)} required maxLength={150} placeholder="Séance de révision samedi" className={`${field} h-9 py-0`} />
            </label>
            <label className="block text-sm">
                <span className="text-muted-foreground">Message</span>
                <textarea value={body} onChange={(e) => setBody(e.target.value)} required maxLength={4000} rows={4}
                    placeholder="Samedi à 9 h, salle 3. Apportez vos copies du concours blanc." className={field} />
            </label>
            {error && <p role="alert" className="rounded-sm border border-crit/30 bg-crit/10 px-3 py-2 text-sm text-crit">{error}</p>}
            <div className="flex items-center justify-between gap-2">
                <span className="text-xs text-muted-foreground">{body.length}/4000</span>
                <Button type="submit" disabled={sending || !title.trim() || !body.trim()}>
                    {sending ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Send aria-hidden="true" />}Publier l'annonce
                </Button>
            </div>
        </form>
    );
}

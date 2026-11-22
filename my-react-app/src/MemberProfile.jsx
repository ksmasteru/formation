// One member of the owner's formation (an assistant or a student), opened from the Membres tab:
// the account, which the owner can correct, give a new password, or delete.
//
//   member  ← GET    /api/v1/members/{id}           { id, name, firstName, lastName, email, role,
//                                                     passwordSetBySelf, passwordSetAt }
//   correct → PUT    /api/v1/members/{id}           { firstName, lastName }
//   reset   → POST   /api/v1/members/{id}/password  { password }: a forgotten password
//   remove  → DELETE /api/v1/members/{id}           the account is deleted
//   link    → POST   /api/v1/members/{id}/login-link  { email, token, link?, expiresAt } (students):
//             signs the student in once, within 72 h; a new link replaces the previous one
//   cancel  → DELETE /api/v1/members/{id}/login-link
import Layout from "./Layout";
import { useEffect, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { ArrowLeft, Copy, KeyRound, Link2, Mail, Pencil, UserMinus } from "lucide-react";
import { cn } from "@/lib/utils";
import { Button } from "@/components/ui/button";
import { apiClient } from "./apiClient";
import { formatDay, localIso, serverMessage } from "@/lib/format";
import { MicroLabel, PanelError, PanelSkeleton } from "@/components/panel";
import { Avatar, MIN_PASSWORD } from "./Members";
import { ROLE_LABEL } from "./roleTabs";

const dayOf = (instant) => (instant ? formatDay(localIso(new Date(instant))) : "—");
const fieldClass = "h-9 w-full rounded-sm border border-input bg-background px-3 text-sm text-foreground outline-none transition-colors focus-visible:border-ring focus-visible:ring-2 focus-visible:ring-ring/30";

function ProfileHeader({ member }) {
    return (
        <section className="console-rise flex flex-wrap items-start gap-4 rounded-md border border-border bg-card p-5">
            <Avatar name={member.name} size="lg" />
            <div className="min-w-0 flex-1">
                <MicroLabel>{ROLE_LABEL[member.role] ?? member.role}</MicroLabel>
                <h1 className="mt-1 truncate text-xl font-semibold tracking-tight text-foreground">{member.name}</h1>
                <p className="mt-1.5 text-sm text-muted-foreground">
                    <a href={`mailto:${member.email}`} className="inline-flex items-center gap-1.5 rounded-sm outline-none hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring">
                        <Mail className="size-3.5" aria-hidden="true" /> {member.email}
                    </a>
                </p>
            </div>
        </section>
    );
}

// the name and the password
function Account({ member, onChanged }) {
    const [editing, setEditing] = useState(null); // "identity" | "password" | null
    const [form, setForm] = useState({ firstName: member.firstName ?? "", lastName: member.lastName ?? "" });
    const [password, setPassword] = useState("");
    const [shown, setShown] = useState(false);
    const [sending, setSending] = useState(false);
    const [error, setError] = useState(null);
    const [done, setDone] = useState(null);
    const set = (key) => (event) => setForm((f) => ({ ...f, [key]: event.target.value }));
    const open = (what) => { setEditing(what); setError(null); setDone(null); };

    const send = async (request, message) => {
        setSending(true);
        setError(null);
        try {
            await request();
            setEditing(null);
            setPassword("");
            setDone(message);
            onChanged();
        }
        catch (err) {
            const fields = err.response?.data?.errors;
            setError(fields && Object.keys(fields).length ? Object.values(fields).join(" ") : serverMessage(err, "La modification n'a pas pu être enregistrée. Réessayez."));
        }
        finally {
            setSending(false);
        }
    };
    const saveIdentity = (event) => {
        event.preventDefault();
        if (!form.firstName.trim() || !form.lastName.trim()) { setError("Le prénom et le nom sont obligatoires."); return; }
        send(() => apiClient.put(`/api/v1/members/${member.id}`, { firstName: form.firstName.trim(), lastName: form.lastName.trim() }),
            "Le compte est à jour.");
    };
    const savePassword = (event) => {
        event.preventDefault();
        if (password.length < MIN_PASSWORD) { setError(`Le mot de passe doit faire au moins ${MIN_PASSWORD} caractères.`); return; }
        send(() => apiClient.post(`/api/v1/members/${member.id}/password`, { password }),
            "Le mot de passe est changé : communiquez-le à ce membre.");
    };

    const passwordLine = member.passwordSetBySelf == null ? ""
        : member.passwordSetBySelf ? `Mot de passe choisi par ce membre le ${dayOf(member.passwordSetAt)}.`
        : `Mot de passe défini par le formateur le ${dayOf(member.passwordSetAt)} : il peut être changé depuis « Mon compte ».`;

    return (
        <section className="mt-6 rounded-md border border-border bg-card px-4 py-4" aria-labelledby="account-title">
            <MicroLabel>Compte</MicroLabel>
            <h2 id="account-title" className="mt-1 text-sm font-semibold text-foreground">Identité et accès</h2>
            {passwordLine && <p className="mt-1 text-xs text-muted-foreground">{passwordLine}</p>}
            {done && <p role="status" className="mt-2 text-sm text-ok">{done}</p>}

            {editing === null && (
                <div className="mt-3 flex flex-wrap gap-2">
                    <Button variant="outline" size="sm" onClick={() => open("identity")}><Pencil aria-hidden="true" /> Corriger le nom</Button>
                    <Button variant="outline" size="sm" onClick={() => open("password")}><KeyRound aria-hidden="true" /> Changer le mot de passe</Button>
                </div>
            )}

            {editing === "identity" && (
                <form onSubmit={saveIdentity} noValidate className="mt-3 grid max-w-xl gap-3 sm:grid-cols-2">
                    <label className="text-sm font-medium text-foreground">Prénom
                        <input className={cn(fieldClass, "mt-1.5")} value={form.firstName} onChange={set("firstName")} autoComplete="off" />
                    </label>
                    <label className="text-sm font-medium text-foreground">Nom
                        <input className={cn(fieldClass, "mt-1.5")} value={form.lastName} onChange={set("lastName")} autoComplete="off" />
                    </label>
                    {error && <p role="alert" className="text-sm text-crit sm:col-span-2">{error}</p>}
                    <div className="flex gap-2 sm:col-span-2">
                        <Button type="submit" size="sm" disabled={sending}>{sending ? "Enregistrement…" : "Enregistrer"}</Button>
                        <Button type="button" variant="ghost" size="sm" onClick={() => setEditing(null)} disabled={sending}>Annuler</Button>
                    </div>
                </form>
            )}

            {editing === "password" && (
                <form onSubmit={savePassword} noValidate className="mt-3 max-w-sm space-y-3">
                    <label className="block text-sm font-medium text-foreground">Nouveau mot de passe
                        <span className="mt-1.5 flex gap-2">
                            <input type={shown ? "text" : "password"} className={fieldClass} value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="new-password" />
                            <Button type="button" variant="outline" size="sm" className="h-9 shrink-0" onClick={() => setShown((v) => !v)} aria-pressed={shown}>{shown ? "Masquer" : "Afficher"}</Button>
                        </span>
                    </label>
                    <p className="text-xs text-muted-foreground">{MIN_PASSWORD} caractères minimum. L'ancien ne fonctionnera plus.</p>
                    {error && <p role="alert" className="text-sm text-crit">{error}</p>}
                    <div className="flex gap-2">
                        <Button type="submit" size="sm" disabled={sending}>{sending ? "Changement…" : "Changer le mot de passe"}</Button>
                        <Button type="button" variant="ghost" size="sm" onClick={() => setEditing(null)} disabled={sending}>Annuler</Button>
                    </div>
                </form>
            )}
        </section>
    );
}

// a login link for a student: sent over WhatsApp, so single use, 72 hours, and a new one replaces the last
function LoginLinkSection({ member }) {
    const [created, setCreated] = useState(null); // { url, expiresAt }
    const [sending, setSending] = useState(false);
    const [error, setError] = useState(null);
    const [copied, setCopied] = useState(false);

    const create = async () => {
        setSending(true);
        setError(null);
        setCopied(false);
        try {
            const { data } = await apiClient.post(`/api/v1/members/${member.id}/login-link`);
            setCreated({ url: data.link ?? `${window.location.origin}/t/${data.token}`, expiresAt: data.expiresAt });
        }
        catch (err) {
            setError(serverMessage(err, "Le lien n'a pas pu être créé. Réessayez."));
        }
        finally {
            setSending(false);
        }
    };
    const cancel = async () => {
        setSending(true);
        setError(null);
        try {
            await apiClient.delete(`/api/v1/members/${member.id}/login-link`);
            setCreated(null);
        }
        catch (err) {
            setError(serverMessage(err, "Le lien n'a pas pu être annulé. Réessayez."));
        }
        finally {
            setSending(false);
        }
    };
    const copy = async () => {
        try {
            await navigator.clipboard.writeText(created.url);
            setCopied(true);
        }
        catch {
            setError("La copie a échoué : sélectionnez le lien et copiez-le.");
        }
    };
    const whatsapp = created && `https://wa.me/?text=${encodeURIComponent(`Votre accès à la formation : ${created.url}`)}`;

    return (
        <section className="mt-6 rounded-md border border-border bg-card px-4 py-4" aria-labelledby="link-title">
            <MicroLabel>Connexion sans mot de passe</MicroLabel>
            <h2 id="link-title" className="mt-1 text-sm font-semibold text-foreground">Lien de connexion</h2>
            <p className="mt-1 text-xs text-muted-foreground">
                Valable 72 h et une seule fois : à l'ouverture, l'étudiant choisit son mot de passe. Un nouveau lien annule le précédent.
            </p>
            {created && (
                <div className="mt-3 space-y-2">
                    <input readOnly value={created.url} onFocus={(e) => e.target.select()} className={cn(fieldClass, "font-mono text-xs")} aria-label="Lien de connexion" />
                    <p className="text-xs text-muted-foreground">Expire le {new Date(created.expiresAt).toLocaleString("fr-FR", { dateStyle: "medium", timeStyle: "short" })}.</p>
                    <div className="flex flex-wrap gap-2">
                        <Button size="sm" variant="outline" onClick={copy}><Copy aria-hidden="true" /> {copied ? "Copié" : "Copier"}</Button>
                        <Button size="sm" variant="outline" asChild><a href={whatsapp} target="_blank" rel="noreferrer">Envoyer sur WhatsApp</a></Button>
                        <Button size="sm" variant="ghost" onClick={cancel} disabled={sending}>Annuler le lien</Button>
                    </div>
                </div>
            )}
            {!created && (
                <Button className="mt-3" size="sm" variant="outline" onClick={create} disabled={sending}>
                    <Link2 aria-hidden="true" /> {sending ? "Création…" : "Créer un lien"}
                </Button>
            )}
            {error && <p role="alert" className="mt-2 text-xs text-crit">{error}</p>}
        </section>
    );
}

// deleting the account
function RemoveMember({ member, onRemoved }) {
    const [confirming, setConfirming] = useState(false);
    const [sending, setSending] = useState(false);
    const [error, setError] = useState(null);
    const remove = async () => {
        setSending(true);
        setError(null);
        try {
            await apiClient.delete(`/api/v1/members/${member.id}`);
            onRemoved();
        }
        catch (err) {
            setError(serverMessage(err, "La suppression n'a pas pu être faite. Réessayez."));
            setSending(false);
        }
    };
    return (
        <section className="mt-6 flex flex-wrap items-center justify-between gap-3 rounded-md border border-dashed border-border px-4 py-3">
            <div>
                <p className="text-sm font-medium text-foreground">Supprimer le compte</p>
                <p className="text-xs text-muted-foreground">Ce membre ne pourra plus se connecter. Définitif.</p>
                {error && <p role="alert" className="mt-1 text-xs text-crit">{error}</p>}
            </div>
            {confirming ? (
                <div className="flex gap-2">
                    <Button variant="ghost" size="sm" onClick={() => setConfirming(false)} disabled={sending}>Annuler</Button>
                    <Button variant="destructive" size="sm" onClick={remove} disabled={sending}>
                        {sending ? "Suppression…" : `Supprimer ${member.name}`}
                    </Button>
                </div>
            ) : (
                <Button variant="outline" size="sm" onClick={() => setConfirming(true)}>
                    <UserMinus aria-hidden="true" /> Supprimer le compte
                </Button>
            )}
        </section>
    );
}

const BackLink = ({ to, children }) => (
    <Link to={to} className="inline-flex items-center gap-1.5 rounded-sm text-sm text-muted-foreground outline-none hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring">
        <ArrowLeft className="size-4" aria-hidden="true" /> {children}
    </Link>
);

const MemberProfile = () => {
    const { id } = useParams();
    const navigate = useNavigate();
    const [member, setMember] = useState(null);
    const [loadError, setLoadError] = useState(null); // { status, message }
    const [attempt, setAttempt] = useState(0);

    // attempt: bumped by Retry and after a change to run this again
    useEffect(() => {
        let cancelled = false;
        apiClient.get(`/api/v1/members/${encodeURIComponent(id)}`)
            .then(({ data }) => { if (!cancelled) { setMember(data); setLoadError(null); } })
            .catch((err) => {
                const status = err.response?.status;
                const message = status === 404 ? "Ce membre n'existe pas ou n'a plus de compte."
                    : "La fiche n'a pas pu être chargée. Vérifiez votre connexion et réessayez.";
                if (!cancelled) setLoadError({ status, message });
            });
        return () => { cancelled = true; };
    }, [id, attempt]);

    const retry = () => {
        setMember(null);
        setLoadError(null);
        setAttempt((n) => n + 1);
    };

    return (
    <Layout active="members" wide>
        <BackLink to="/members">Membres</BackLink>
        <div className="mt-4">
            {!member && !loadError && (
                <div className="rounded-md border border-border bg-card"><PanelSkeleton rows={5} /></div>
            )}
            {loadError && (
                <div className="rounded-md border border-border bg-card">
                    <PanelError message={loadError.message} onRetry={loadError.status === 404 ? undefined : retry} />
                </div>
            )}
            {member && (
                <>
                    <ProfileHeader member={member} />
                    <Account key={member.name} member={member} onChanged={() => setAttempt((n) => n + 1)} />
                    {member.role === "STUDENT" && <LoginLinkSection member={member} />}
                    <RemoveMember member={member}
                        onRemoved={() => navigate("/members", { state: { notice: `Le compte de ${member.name} est supprimé.` } })} />
                </>
            )}
        </div>
    </Layout>)
}

export default MemberProfile;

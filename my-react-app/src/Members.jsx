// The members of the owner's formation (assistants and students): the Membres tab, OWNER only.
//
//   list    ← GET  /api/v1/members   { formation, members: [{ id, name, firstName, lastName, email, role,
//                                       passwordSetBySelf, passwordSetAt }] }
//   create  → POST /api/v1/members   { firstName, lastName, email, password, role: ASSISTANT }
//
// The owner creates assistants only; the students are created by the platform's administrator, who
// assigns them to a formation (Formations.jsx, DESIGN D-54).
// A card opens the member's page (MemberProfile.jsx): name correction, password, removal.
import Layout from "./Layout";
import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { UserRoundPlus, Users } from "lucide-react";
import { cn } from "@/lib/utils";
import { Button } from "@/components/ui/button";
import { Sheet, SheetContent, SheetDescription, SheetHeader, SheetTitle } from "@/components/ui/sheet";
import { apiClient } from "./apiClient";
import { EmptyState, ErrorBanner, PageHeader } from "@/components/page";
import DeskTable, { TwoLines } from "@/components/DeskTable";
import { DESK, useMinWidth } from "./useMinWidth";
import { ROLE_LABEL } from "./roleTabs";
import { done } from "./done";
import { plural, serverMessage } from "@/lib/format";
import { MicroLabel } from "@/components/panel";

export const MIN_PASSWORD = 8;

const inputClass = "h-9 w-full rounded-sm border border-input bg-background px-3 text-sm text-foreground placeholder:text-subtle outline-none transition-colors focus-visible:border-ring focus-visible:ring-2 focus-visible:ring-ring/30 aria-[invalid=true]:border-crit";

// "Prénom Nom" -> "PN"
const initials = (name) =>
    (name ?? "?").trim().split(/\s+/).slice(0, 2).map((part) => part[0]?.toUpperCase() ?? "").join("") || "?";

export const Avatar = ({ name, size = "md" }) => (
    <span aria-hidden="true"
        className={cn("flex shrink-0 items-center justify-center rounded-sm bg-primary/12 font-data font-semibold text-primary ring-1 ring-inset ring-primary/25",
            size === "lg" ? "size-14 text-lg" : "size-10 text-sm")}>
        {initials(name)}
    </span>
);

function MemberCard({ member }) {
    return (
        <li className="group relative flex items-start gap-3 rounded-md border border-border bg-card p-4 transition-colors hover:border-input focus-within:border-input">
            <Avatar name={member.name} />
            <div className="min-w-0 flex-1">
                {/* the whole card opens their page */}
                <Link to={`/members/${member.id}`}
                    className="[overflow-wrap:anywhere] font-medium text-foreground outline-none after:absolute after:inset-0 after:rounded-md focus-visible:after:ring-2 focus-visible:after:ring-ring">
                    {member.name}
                </Link>
                <p className="mt-0.5 truncate text-xs text-muted-foreground">{member.email}</p>
            </div>
        </li>
    );
}

const COLUMNS = [
    { key: "name", label: "Membre", width: "minmax(0,2fr)", cell: (m) => (
        <span className="flex items-center gap-3"><Avatar name={m.name} /><span className="min-w-0"><TwoLines strong main={m.name} sub={m.email} /></span></span>
    ) },
    { key: "role", label: "Rôle", width: "minmax(0,1fr)", cell: (m) => ROLE_LABEL[m.role] ?? m.role },
    { key: "password", label: "Mot de passe", width: "minmax(0,1fr)", cell: (m) => (m.passwordSetBySelf ? "Choisi par le membre" : "Donné à la création") },
];

const CardsSkeleton = () => (
    <ul className="grid grid-cols-1 gap-3 md:grid-cols-2 xl:grid-cols-3" role="status" aria-label="Chargement">
        {[0, 1, 2].map((i) => (
            <li key={i} className="h-[74px] animate-pulse rounded-md border border-border bg-card" style={{ animationDelay: `${i * 120}ms` }} />
        ))}
    </ul>
);

const EMPTY_FORM = { firstName: "", lastName: "", email: "", password: "", role: "ASSISTANT" };

function validate(form) {
    const errors = {};
    if (!form.firstName.trim()) errors.firstName = "Le prénom est obligatoire.";
    if (!form.lastName.trim()) errors.lastName = "Le nom est obligatoire.";
    if (!form.email.trim()) errors.email = "L'e-mail est obligatoire.";
    else if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email.trim())) errors.email = "Cet e-mail n'est pas valide.";
    if (form.password.length < MIN_PASSWORD) errors.password = `${MIN_PASSWORD} caractères minimum.`;
    return errors;
}

// a new assistant in the formation, who helps with documents and exams
function CreatePanel({ onCreated }) {
    const [form, setForm] = useState(EMPTY_FORM);
    const [errors, setErrors] = useState({});
    const [formError, setFormError] = useState(null);
    const [sending, setSending] = useState(false);
    const [shown, setShown] = useState(false);
    const set = (key) => (event) => setForm((f) => ({ ...f, [key]: event.target.value }));

    const submit = async (event) => {
        event.preventDefault();
        const found = validate(form);
        setErrors(found);
        setFormError(null);
        if (Object.keys(found).length) return;
        setSending(true);
        try {
            const body = { firstName: form.firstName.trim(), lastName: form.lastName.trim(), email: form.email.trim(),
                password: form.password, role: form.role };
            const { data } = await apiClient.post("/api/v1/members", body);
            onCreated(data);
            setForm(EMPTY_FORM);
        }
        catch (err) {
            const fieldErrors = err.response?.data?.errors;
            if (fieldErrors && Object.keys(fieldErrors).length) setErrors(fieldErrors);
            else setFormError(serverMessage(err, "Le compte n'a pas pu être créé. Vérifiez votre connexion et réessayez."));
        }
        finally {
            setSending(false);
        }
    };

    const field = (key, label, input, hint) => (
        <div>
            <label htmlFor={`new-${key}`} className="text-sm font-medium text-foreground">{label}</label>
            <div className="mt-1.5">{input}</div>
            {errors[key]
                ? <p id={`new-${key}-error`} className="mt-1 text-xs text-crit">{errors[key]}</p>
                : hint && <p className="mt-1 text-xs text-muted-foreground">{hint}</p>}
        </div>
    );
    const described = (key) => ({ id: `new-${key}`, "aria-invalid": Boolean(errors[key]), "aria-describedby": errors[key] ? `new-${key}-error` : undefined });

    return (
        <form onSubmit={submit} noValidate className="space-y-4 px-4">
            <p className="text-sm text-muted-foreground">Un assistant gère les documents, les tests et les corrigés, et voit les résultats. Les comptes étudiants, eux, sont créés par l'administrateur de la plateforme.</p>
            <div className="grid grid-cols-2 gap-3">
                {field("firstName", "Prénom", <input {...described("firstName")} className={inputClass} value={form.firstName} onChange={set("firstName")} autoComplete="off" />)}
                {field("lastName", "Nom", <input {...described("lastName")} className={inputClass} value={form.lastName} onChange={set("lastName")} autoComplete="off" />)}
            </div>
            {field("email", "E-mail", <input {...described("email")} type="email" className={inputClass} value={form.email} onChange={set("email")} autoComplete="off" />,
                "Il se connectera avec cet e-mail.")}
            {field("password", "Mot de passe", (
                <div className="flex gap-2">
                    <input {...described("password")} type={shown ? "text" : "password"} className={inputClass} value={form.password} onChange={set("password")} autoComplete="new-password" />
                    <Button type="button" variant="outline" size="sm" className="h-9 shrink-0" onClick={() => setShown((v) => !v)} aria-pressed={shown}>
                        {shown ? "Masquer" : "Afficher"}
                    </Button>
                </div>
            ), `${MIN_PASSWORD} caractères minimum. Communiquez-le-lui : il pourra le changer depuis « Mon compte ».`)}
            {formError && <p role="alert" className="rounded-sm border border-crit/30 bg-crit/10 px-3 py-2 text-sm text-crit">{formError}</p>}
            <Button type="submit" className="w-full" disabled={sending}>
                {sending ? "Création…" : "Créer le compte"}
            </Button>
        </form>
    );
}

function Group({ title, members }) {
    if (members.length === 0) return null;
    return (
        <section className="mt-6">
            <MicroLabel as="h2" className="mb-2">{title} · {members.length}</MicroLabel>
            <ul className="grid grid-cols-1 gap-3 md:grid-cols-2 xl:grid-cols-3">
                {members.map((member) => <MemberCard key={member.id} member={member} />)}
            </ul>
        </section>
    );
}

const Members = () => {
    const [data, setData] = useState(null); // null = still loading
    const [attempt, setAttempt] = useState(0);
    const [loadError, setLoadError] = useState(null);
    const [creating, setCreating] = useState(false);
    const desk = useMinWidth(DESK);

    // attempt: bumped by Retry and after a creation to run this again
    useEffect(() => {
        let cancelled = false;
        apiClient.get("/api/v1/members")
            .then(({ data }) => { if (!cancelled) { setData(data); setLoadError(null); } })
            .catch((err) => {
                if (cancelled) return;
                setLoadError(serverMessage(err, "Les membres n'ont pas pu être chargés. Vérifiez votre connexion et réessayez."));
                setData({ formation: null, members: [] });
            });
        return () => { cancelled = true; };
    }, [attempt]);

    const created = (member) => {
        setCreating(false);
        setAttempt((n) => n + 1);
        done(`Compte créé pour ${member.name}`, { description: `Il peut se connecter avec ${member.email}.` });
    };

    const loading = data === null;
    const members = data?.members ?? [];
    const students = members.filter((m) => m.role === "STUDENT");
    const assistants = members.filter((m) => m.role === "ASSISTANT");

    return (
    <Layout active="members">
        <PageHeader page="members" title="Membres"
            subtitle={data?.formation ? `Les assistants et les étudiants de « ${data.formation} ».` : "Les assistants et les étudiants de votre formation."}>
            <Button onClick={() => setCreating(true)} disabled={loading}>
                <UserRoundPlus aria-hidden="true" /> Nouvel assistant
            </Button>
        </PageHeader>

        <div className="mt-6">
            {loading && <CardsSkeleton />}
            {!loading && loadError && <ErrorBanner message={loadError} onRetry={() => { setData(null); setAttempt((n) => n + 1); }} />}
            {!loading && !loadError && members.length === 0 && (
                <EmptyState icon={<Users className="size-5" aria-hidden="true" />} title="Aucun membre pour l'instant"
                    hint="Vos étudiants apparaîtront ici dès que l'administrateur aura créé leurs comptes." />
            )}
        </div>
        {!loading && !loadError && members.length > 0 && (desk ? (
            <>
                <p className="mb-3 text-sm text-muted-foreground">
                    {assistants.length} {plural(assistants.length, "assistant")} · {students.length} {plural(students.length, "étudiant")}
                </p>
                <DeskTable label="Membres" columns={COLUMNS} rows={[...assistants, ...students]} keyOf={(m) => m.id} to={(m) => `/members/${m.id}`} />
            </>
        ) : (
            <>
                <Group title={`${plural(assistants.length, "Assistant")}`} members={assistants} />
                <Group title={`${plural(students.length, "Étudiant")}`} members={students} />
            </>
        ))}

        <Sheet open={creating} onOpenChange={setCreating}>
            <SheetContent className="w-full gap-0 overflow-y-auto font-ui sm:max-w-md">
                <SheetHeader className="mb-2">
                    <SheetTitle>Nouvel assistant</SheetTitle>
                    <SheetDescription>Un compte assistant dans votre formation.</SheetDescription>
                </SheetHeader>
                {creating && <CreatePanel onCreated={created} />}
            </SheetContent>
        </Sheet>
    </Layout>)
}

export default Members;

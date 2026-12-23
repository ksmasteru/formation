// The platform owner's page (SUPER_ADMIN): every formation, a new formation with its owner (the
// trainer, who then creates the formation's assistants), and the students: each one created here and
// assigned to a formation, so to its trainer (DESIGN D-54).
//
//   list     ← GET  /api/admin/formations                 [{ id, name, createdAt, ownerName, ownerEmail, students, assistants }]
//   create   → POST /api/admin/formations                 { name, owner: { firstName, lastName, email, password } }
//   student  → POST /api/admin/formations/{id}/students   { firstName, lastName, email, password }
import { useEffect, useState } from "react";
import { Navigate } from "react-router-dom";
import { Building2, Plus, UserRoundPlus } from "lucide-react";
import { Button } from "@/components/ui/button";
import { apiClient } from "./apiClient";
import { useAuth } from "./AuthContext";
import Layout from "./Layout";
import { EmptyState, ErrorBanner, ListSkeleton, PageHeader } from "@/components/page";
import { formatDay, localIso, plural, serverMessage } from "@/lib/format";
import DeskTable, { Figure, TwoLines } from "@/components/DeskTable";
import { DESK, useMinWidth } from "./useMinWidth";
import { MIN_PASSWORD } from "./Members";
import { done } from "./done";

const inputClass = "mt-1.5 h-9 w-full rounded-sm border border-input bg-background px-3 text-sm text-foreground outline-none transition-colors focus-visible:border-ring focus-visible:ring-2 focus-visible:ring-ring/30 aria-[invalid=true]:border-crit";
const EMPTY = { name: "", firstName: "", lastName: "", email: "", password: "" };

function CreateFormation({ onCreated, onCancel }) {
  const [form, setForm] = useState(EMPTY);
  const [errors, setErrors] = useState({});
  const [formError, setFormError] = useState(null);
  const [sending, setSending] = useState(false);
  const set = (key) => (event) => setForm((f) => ({ ...f, [key]: event.target.value }));

  const submit = async (event) => {
    event.preventDefault();
    const found = {};
    if (!form.name.trim()) found.name = "Le nom de la formation est obligatoire.";
    if (!form.firstName.trim()) found.firstName = "Le prénom est obligatoire.";
    if (!form.lastName.trim()) found.lastName = "Le nom est obligatoire.";
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email.trim())) found.email = "Cet e-mail n'est pas valide.";
    if (form.password.length < MIN_PASSWORD) found.password = `${MIN_PASSWORD} caractères minimum.`;
    setErrors(found);
    setFormError(null);
    if (Object.keys(found).length) return;
    setSending(true);
    try {
      const { data } = await apiClient.post("/api/admin/formations", {
        name: form.name.trim(),
        owner: { firstName: form.firstName.trim(), lastName: form.lastName.trim(), email: form.email.trim(), password: form.password },
      });
      onCreated(data);
    } catch (err) {
      // field errors come back keyed by path: "owner.email" -> "email"
      const fields = err.response?.data?.errors;
      if (fields && Object.keys(fields).length)
        setErrors(Object.fromEntries(Object.entries(fields).map(([k, v]) => [k.replace(/^owner\./, ""), v])));
      else setFormError(serverMessage(err, "La formation n'a pas pu être créée. Réessayez."));
    } finally {
      setSending(false);
    }
  };

  const field = (key, label, props = {}) => (
    <label className="block text-sm font-medium text-foreground">
      {label}
      <input className={inputClass} value={form[key]} onChange={set(key)} aria-invalid={Boolean(errors[key])} autoComplete="off" {...props} />
      {errors[key] && <span className="mt-1 block text-xs font-normal text-crit">{errors[key]}</span>}
    </label>
  );

  return (
    <form onSubmit={submit} noValidate className="mt-6 max-w-3xl space-y-4 rounded-md border border-border bg-card p-4">
      <h2 className="text-sm font-semibold text-foreground">Nouvelle formation</h2>
      {field("name", "Nom de la formation", { placeholder: "Ex. : Concours ISPITS 2027 — Casablanca" })}
      <p className="text-xs text-muted-foreground">Son formateur (propriétaire), qui créera ensuite les comptes de ses assistants :</p>
      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
        {field("firstName", "Prénom")}
        {field("lastName", "Nom")}
        {field("email", "E-mail", { type: "email" })}
        {field("password", "Mot de passe", { type: "password", autoComplete: "new-password" })}
      </div>
      {formError && <p role="alert" className="rounded-sm border border-crit/30 bg-crit/10 px-3 py-2 text-sm text-crit">{formError}</p>}
      <div className="flex gap-2">
        <Button type="submit" size="sm" disabled={sending}>{sending ? "Création…" : "Créer la formation"}</Button>
        <Button type="button" variant="ghost" size="sm" onClick={onCancel} disabled={sending}>Annuler</Button>
      </div>
    </form>
  );
}

// a student account in a formation: the trainer is the formation's owner
function CreateStudent({ formations, formationId, onCreated, onCancel }) {
  const [form, setForm] = useState({ formationId: formationId ?? formations[0]?.id ?? "", firstName: "", lastName: "", email: "", password: "" });
  const [errors, setErrors] = useState({});
  const [formError, setFormError] = useState(null);
  const [sending, setSending] = useState(false);
  const set = (key) => (event) => setForm((f) => ({ ...f, [key]: event.target.value }));

  const submit = async (event) => {
    event.preventDefault();
    const found = {};
    if (!form.formationId) found.formationId = "Choisissez la formation.";
    if (!form.firstName.trim()) found.firstName = "Le prénom est obligatoire.";
    if (!form.lastName.trim()) found.lastName = "Le nom est obligatoire.";
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email.trim())) found.email = "Cet e-mail n'est pas valide.";
    if (form.password.length < MIN_PASSWORD) found.password = `${MIN_PASSWORD} caractères minimum.`;
    setErrors(found);
    setFormError(null);
    if (Object.keys(found).length) return;
    setSending(true);
    try {
      const { data } = await apiClient.post(`/api/admin/formations/${form.formationId}/students`, {
        firstName: form.firstName.trim(), lastName: form.lastName.trim(), email: form.email.trim(), password: form.password,
      });
      onCreated(data, formations.find((f) => f.id === form.formationId));
    } catch (err) {
      const fields = err.response?.data?.errors;
      if (fields && Object.keys(fields).length) setErrors(fields);
      else setFormError(serverMessage(err, "Le compte n'a pas pu être créé. Réessayez."));
    } finally {
      setSending(false);
    }
  };

  const field = (key, label, props = {}) => (
    <label className="block text-sm font-medium text-foreground">
      {label}
      <input className={inputClass} value={form[key]} onChange={set(key)} aria-invalid={Boolean(errors[key])} autoComplete="off" {...props} />
      {errors[key] && <span className="mt-1 block text-xs font-normal text-crit">{errors[key]}</span>}
    </label>
  );

  return (
    <form onSubmit={submit} noValidate className="mt-6 max-w-3xl space-y-4 rounded-md border border-border bg-card p-4">
      <h2 className="text-sm font-semibold text-foreground">Nouvel étudiant</h2>
      <label className="block text-sm font-medium text-foreground">
        Formation (et son formateur)
        <select className={inputClass} value={form.formationId} onChange={set("formationId")} aria-invalid={Boolean(errors.formationId)}>
          {formations.map((f) => <option key={f.id} value={f.id}>{f.name}{f.ownerName ? ` — ${f.ownerName}` : ""}</option>)}
        </select>
        {errors.formationId && <span className="mt-1 block text-xs font-normal text-crit">{errors.formationId}</span>}
      </label>
      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
        {field("firstName", "Prénom")}
        {field("lastName", "Nom")}
        {field("email", "E-mail", { type: "email" })}
        {field("password", "Mot de passe", { type: "password", autoComplete: "new-password" })}
      </div>
      <p className="text-xs text-muted-foreground">Communiquez-lui son e-mail et son mot de passe : il pourra le changer depuis « Mon compte ». Son formateur le verra dans ses membres.</p>
      {formError && <p role="alert" className="rounded-sm border border-crit/30 bg-crit/10 px-3 py-2 text-sm text-crit">{formError}</p>}
      <div className="flex gap-2">
        <Button type="submit" size="sm" disabled={sending}>{sending ? "Création…" : "Créer l'étudiant"}</Button>
        <Button type="button" variant="ghost" size="sm" onClick={onCancel} disabled={sending}>Annuler</Button>
      </div>
    </form>
  );
}

export default function Formations() {
  const { isAdmin, isLoading } = useAuth();
  const [formations, setFormations] = useState(null);
  const [error, setError] = useState(null);
  const [attempt, setAttempt] = useState(0);
  const [creating, setCreating] = useState(false);
  // the student form: null closed, "" any formation, else that formation preselected
  const [addingStudentTo, setAddingStudentTo] = useState(null);
  const desk = useMinWidth(DESK);

  useEffect(() => {
    if (!isAdmin) return; // about to redirect below
    let cancelled = false;
    apiClient.get("/api/admin/formations")
      .then(({ data }) => { if (!cancelled) { setFormations(data); setError(null); } })
      .catch((err) => !cancelled && setError(serverMessage(err, "Les formations n'ont pas pu être chargées.")));
    return () => { cancelled = true; };
  }, [isAdmin, attempt]);

  // wait for the session to be restored before deciding; the backend refuses other roles anyway
  if (isLoading) return null;
  if (!isAdmin) return <Navigate to="/" replace />;

  // the form opens at the top of the page, wherever the button was
  const addStudent = (id) => { setCreating(false); setAddingStudentTo(id); window.scrollTo({ top: 0 }); };
  const addButton = (f) => (
    <Button size="sm" variant="outline" className="relative z-[1]" onClick={() => addStudent(f.id)} aria-label={`Nouvel étudiant dans ${f.name}`}>
      <UserRoundPlus aria-hidden="true" /> Étudiant
    </Button>
  );
  const createdOn = (f) => formatDay(localIso(new Date(f.createdAt)));
  const columns = [
    { key: "name", label: "Formation", width: "minmax(0,1.6fr)", cell: (f) => <TwoLines strong main={f.name} sub={`Créée le ${createdOn(f)}`} /> },
    { key: "owner", label: "Formateur", width: "minmax(0,1.4fr)", cell: (f) => <TwoLines main={f.ownerName} sub={f.ownerEmail} /> },
    { key: "students", label: "Étudiants", width: "6rem", end: true, cell: (f) => <Figure>{f.students}</Figure> },
    { key: "assistants", label: "Assistants", width: "6.5rem", end: true, cell: (f) => <Figure>{f.assistants}</Figure> },
    { key: "add", label: "Ajouter", width: "8rem", end: true, cell: addButton },
  ];

  return (
    <Layout active="formations">
      <PageHeader page="formations" title="Formations" subtitle="Chaque formation, son formateur, ses assistants et ses étudiants.">
        {addingStudentTo === null && formations?.length > 0 && (
          <Button variant="outline" onClick={() => addStudent("")}><UserRoundPlus aria-hidden="true" /> Nouvel étudiant</Button>
        )}
        {!creating && <Button onClick={() => { setAddingStudentTo(null); setCreating(true); }}><Plus aria-hidden="true" /> Nouvelle formation</Button>}
      </PageHeader>

      {addingStudentTo !== null && formations?.length > 0 && (
        <CreateStudent key={addingStudentTo} formations={formations} formationId={addingStudentTo || null}
          onCancel={() => setAddingStudentTo(null)}
          onCreated={(student, formation) => {
            setAddingStudentTo(null);
            done(`Compte créé pour ${student.name}`, { description: `${student.email}, dans « ${formation?.name} ».` });
            setAttempt((n) => n + 1);
          }} />
      )}

      {creating && (
        <CreateFormation onCancel={() => setCreating(false)}
          onCreated={(formation) => { setCreating(false); setAttempt((n) => n + 1); done(`« ${formation?.name ?? "La formation"} » est créée.`); }} />
      )}

      <div className="mt-6">
        {error && <ErrorBanner message={error} onRetry={() => { setError(null); setAttempt((n) => n + 1); }} />}
        {!error && formations === null && <ListSkeleton />}
        {formations?.length === 0 && (
          <EmptyState icon={<Building2 className="size-5" aria-hidden="true" />} title="Aucune formation"
            hint="Créez la première, avec son formateur." />
        )}
        {formations?.length > 0 && (
          <p className="mb-3 text-sm text-muted-foreground">{formations.length} {plural(formations.length, "formation")}</p>
        )}
        {formations?.length > 0 && desk && <DeskTable label="Formations" columns={columns} rows={formations} keyOf={(f) => f.id} />}
        {formations?.length > 0 && !desk && (
          <ul className="divide-y divide-border rounded-md border border-border bg-card">
            {formations.map((f) => (
              <li key={f.id} className="flex flex-wrap items-center justify-between gap-2 px-4 py-3">
                <div className="min-w-0">
                  <p className="[overflow-wrap:anywhere] font-medium text-foreground">{f.name}</p>
                  <p className="truncate text-xs text-muted-foreground">
                    {f.ownerName ? `${f.ownerName} · ${f.ownerEmail}` : "Sans formateur"} · créée le {createdOn(f)}
                  </p>
                </div>
                <div className="flex items-center gap-3">
                  <span className="font-data text-xs text-muted-foreground">
                    {f.students} {plural(f.students, "étudiant")} · {f.assistants} {plural(f.assistants, "assistant")}
                  </span>
                  {addButton(f)}
                </div>
              </li>
            ))}
          </ul>
        )}
      </div>
    </Layout>
  );
}

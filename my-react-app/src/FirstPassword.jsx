// Where a student lands after a login link (/bienvenue): they choose their password before anything
// else (the backend refuses every other call meanwhile). Then the session is refreshed, so the new
// access token no longer says a password is due, and the app opens.
//
//   set → POST /api/v1/users/me/first-password   { newPassword }
import { useState } from "react";
import { Navigate, useNavigate } from "react-router-dom";
import { KeyRound } from "lucide-react";
import { Button } from "@/components/ui/button";
import { apiClient } from "./apiClient";
import { useAuth } from "./AuthContext";
import { serverMessage } from "@/lib/format";
import { homeFor } from "./roleTabs";

const MIN_PASSWORD = 8;
const fieldClass = "mt-1.5 h-10 w-full rounded-sm border border-input bg-background px-3 text-sm text-foreground outline-none transition-colors focus-visible:border-ring focus-visible:ring-2 focus-visible:ring-ring/30";

export default function FirstPassword() {
  const { refreshSession, user } = useAuth();
  const navigate = useNavigate();
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [error, setError] = useState(null);
  const [sending, setSending] = useState(false);

  // already done (an old bookmark): nothing to choose
  if (user && !user.mustChangePassword) return <Navigate to={homeFor(user.role)} replace />;

  const submit = async (event) => {
    event.preventDefault();
    if (password.length < MIN_PASSWORD) return setError(`Le mot de passe doit faire au moins ${MIN_PASSWORD} caractères.`);
    if (password !== confirm) return setError("Les deux mots de passe ne sont pas les mêmes.");
    setSending(true);
    setError(null);
    try {
      await apiClient.post("/api/v1/users/me/first-password", { newPassword: password });
      const data = await refreshSession();
      navigate(homeFor(data.Role), { replace: true });
    } catch (err) {
      const fields = err.response?.data?.errors;
      setError(fields ? Object.values(fields).join(" ") : serverMessage(err, "Le mot de passe n'a pas pu être enregistré. Réessayez."));
      setSending(false);
    }
  };

  return (
    <div className="flex min-h-screen items-center justify-center bg-background px-4 font-ui text-foreground">
      <form onSubmit={submit} noValidate className="w-full max-w-sm rounded-md border border-border bg-card p-6 shadow-sm">
        <KeyRound className="size-6 text-primary" aria-hidden="true" />
        <h1 className="mt-3 text-lg font-semibold">Bienvenue ! Choisissez votre mot de passe</h1>
        <p className="mt-1 text-sm text-muted-foreground">
          Le lien que vous avez ouvert ne fonctionne qu'une fois. Vous vous connecterez ensuite avec votre e-mail et ce mot de passe.
        </p>
        <label className="mt-4 block text-sm font-medium">Mot de passe
          <input type="password" className={fieldClass} value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="new-password" autoFocus />
        </label>
        <label className="mt-3 block text-sm font-medium">Confirmez-le
          <input type="password" className={fieldClass} value={confirm} onChange={(e) => setConfirm(e.target.value)} autoComplete="new-password" />
        </label>
        <p className="mt-2 text-xs text-muted-foreground">{MIN_PASSWORD} caractères minimum.</p>
        {error && <p role="alert" className="mt-3 rounded-sm border border-crit/30 bg-crit/10 px-3 py-2 text-sm text-crit">{error}</p>}
        <Button type="submit" className="mt-4 w-full" disabled={sending}>{sending ? "Enregistrement…" : "Enregistrer et continuer"}</Button>
      </form>
    </div>
  );
}

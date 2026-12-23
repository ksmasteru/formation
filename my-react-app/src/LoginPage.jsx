import { useState } from "react";
import { useNavigate, useLocation } from "react-router-dom";
import { Button } from "@/components/ui/button";
import { useAuth } from "./AuthContext";
import { ThemeToggle } from "./Layout";
import AppLogo, { APP_NAME } from "./AppLogo";
import { homeFor } from "./roleTabs";

export default function LoginPage() {
  const { login } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();

  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  async function handleSubmit(event) {
    event.preventDefault();
    setError(null);
    setIsSubmitting(true);

    try {
      const data = await login(email, password);
      // each role opens on its first link (roleTabs.js)
      navigate(location.state?.from?.pathname || homeFor(data.Role), { replace: true });
    } catch (err) {
      const status = err.response?.status;
      if (status === 401 || status === 403) {
        setError("E-mail ou mot de passe incorrect.");
      } else {
        setError(err.response ? "La connexion n'a pas abouti. Réessayez dans un instant." : "Le serveur ne répond pas. Vérifiez votre connexion et réessayez.");
      }
    } finally {
      setIsSubmitting(false);
    }
  }

  const field = "mt-1.5 h-[52px] w-full rounded-md border border-input bg-background px-3.5 text-[17px] text-foreground outline-none focus-visible:border-ring focus-visible:ring-2 focus-visible:ring-ring/30";
  return (
    // on a phone the form is in the lower half, in the thumb's reach; in the middle on a computer
    <div lang="fr" className="flex min-h-dvh flex-col items-center justify-end bg-background px-4 pb-[calc(2rem+env(safe-area-inset-bottom))] pt-16 font-ui text-foreground sm:justify-center sm:pb-16">
      <div className="fixed right-3 top-3">
        <ThemeToggle className="flex size-11 items-center justify-center rounded-sm text-muted-foreground outline-none hover:bg-accent hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring" />
      </div>
      <div className="flex flex-1 flex-col items-center justify-center text-center sm:mb-8 sm:flex-none">
        <AppLogo className="size-16" />
        <h1 className="mt-4 text-2xl font-semibold tracking-tight">{APP_NAME}</h1>
        <p className="mt-1 text-sm text-muted-foreground">Vos cours, vos tests et votre progression.</p>
      </div>

      <form onSubmit={handleSubmit} className="w-full max-w-sm space-y-4 rounded-md border border-border bg-card p-5 sm:p-6">
        <label htmlFor="email" className="block text-sm font-medium">E-mail
          <input id="email" type="email" required autoComplete="email" enterKeyHint="next" value={email} onChange={(e) => setEmail(e.target.value)} className={field} />
        </label>
        <label htmlFor="password" className="block text-sm font-medium">Mot de passe
          <input id="password" type="password" required autoComplete="current-password" enterKeyHint="go" value={password} onChange={(e) => setPassword(e.target.value)} className={field} />
        </label>
        {error && <p role="alert" className="rounded-md border border-crit/30 bg-crit/10 px-3 py-2 text-sm text-crit">{error}</p>}
        <Button type="submit" disabled={isSubmitting} className="h-[52px] w-full text-base">{isSubmitting ? "Connexion…" : "Se connecter"}</Button>
      </form>

      {/* accounts are created for people: students by the platform's administrator, assistants by the trainer */}
      <p className="mt-5 text-center text-sm text-muted-foreground">Pas encore de compte ? Demandez-le à votre formateur.</p>
    </div>
  );
}

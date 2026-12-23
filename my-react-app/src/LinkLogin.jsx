// Where an owner's login link lands: /t/:token signs the student in and opens their first page.
// Nothing to type.
//
//   token → POST /api/auth/link   ({ token } → the same tokens as /login)
//
// A link works once (it is often forwarded): the student then chooses a password
// (FirstPassword.jsx, /bienvenue). The page replaces itself in the history so Back doesn't
// try the used link again.
import { useEffect, useRef, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { Loader2 } from "lucide-react";
import { useAuth } from "./AuthContext";
import AppLogo from "./AppLogo";
import { homeFor } from "./roleTabs";

export default function LinkLogin() {
  const { token } = useParams();
  const { loginWithLink } = useAuth();
  const navigate = useNavigate();
  const [failed, setFailed] = useState(false);
  // a link works once: a second attempt (the effect run twice) would be refused
  const started = useRef(false);

  useEffect(() => {
    if (started.current) return;
    started.current = true;
    const signIn = async () => {
      try {
        const data = await loginWithLink(token);
        navigate(data.mustChangePassword ? "/bienvenue" : homeFor(data.Role), { replace: true });
      } catch (err) {
        console.log("login link refused", err);
        setFailed(true);
      }
    };
    signIn();
  }, [token, loginWithLink, navigate]);

  return (
    <div className="flex min-h-dvh items-center justify-center bg-background px-4 font-ui text-foreground">
      <div className="w-full max-w-sm rounded-md border border-border bg-card p-8 text-center">
        <AppLogo className="mx-auto size-9" />
        {failed ? (
          <>
            <p className="mt-6 text-sm font-semibold text-foreground">Ce lien ne fonctionne plus</p>
            <p className="mt-2 text-sm text-muted-foreground">
              Il a expiré, a déjà servi ou a été annulé. Demandez un nouveau lien à votre formateur.
            </p>
            <Link to="/login" className="mt-6 inline-block text-sm font-medium text-primary hover:underline">
              Se connecter avec un mot de passe
            </Link>
          </>
        ) : (
          <div className="mt-6 flex flex-col items-center gap-3 text-sm text-muted-foreground">
            <Loader2 className="h-5 w-5 animate-spin text-primary" />
            Connexion…
          </div>
        )}
      </div>
    </div>
  );
}

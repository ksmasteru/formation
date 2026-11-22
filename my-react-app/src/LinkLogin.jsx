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
    <div className="flex min-h-screen items-center justify-center bg-slate-50 px-4 dark:bg-slate-900">
      <div className="w-full max-w-sm rounded-2xl border border-slate-200 bg-white p-8 text-center shadow-sm dark:border-slate-700 dark:bg-slate-800">
        <AppLogo className="mx-auto size-9" />
        {failed ? (
          <>
            <p className="mt-6 text-sm font-semibold text-slate-900 dark:text-slate-100">Ce lien ne fonctionne plus</p>
            <p className="mt-2 text-sm text-slate-500 dark:text-slate-400">
              Il a expiré, a déjà servi ou a été annulé. Demandez un nouveau lien à votre formateur.
            </p>
            <Link to="/login" className="mt-6 inline-block text-sm font-medium text-[#1A75BC] hover:underline dark:text-[#5BC6E8]">
              Se connecter avec un mot de passe
            </Link>
          </>
        ) : (
          <div className="mt-6 flex flex-col items-center gap-3 text-sm text-slate-500 dark:text-slate-400">
            <Loader2 className="h-5 w-5 animate-spin text-[#1A75BC]" />
            Connexion…
          </div>
        )}
      </div>
    </div>
  );
}

// The connection, always visible (ui-practices P6, DESIGN D-76): offline, a small pill says « Hors connexion » until the
// network is back; then « Connexion rétablie » for 3 s. At the bottom of the screen, above the phone's bar and a page's
// row of actions (--float-bottom, index.css); taps go through it. Mounted once, in App.jsx.
import { useEffect, useState } from "react";
import { Wifi, WifiOff } from "lucide-react";
import { cn } from "@/lib/utils";

export default function ConnectionStatus() {
  const [online, setOnline] = useState(() => navigator.onLine);
  const [back, setBack] = useState(false);

  useEffect(() => {
    let timer;
    const goOffline = () => { clearTimeout(timer); setBack(false); setOnline(false); };
    const goOnline = () => {
      setOnline(true);
      setBack(true);
      clearTimeout(timer);
      timer = setTimeout(() => setBack(false), 3000);
    };
    window.addEventListener("offline", goOffline);
    window.addEventListener("online", goOnline);
    return () => {
      window.removeEventListener("offline", goOffline);
      window.removeEventListener("online", goOnline);
      clearTimeout(timer);
    };
  }, []);

  return (
    <div role="status" aria-live="polite" data-connection lang="fr"
      className="pointer-events-none fixed inset-x-0 bottom-[var(--float-bottom)] z-50 flex justify-center px-4 font-ui print:hidden">
      {(!online || back) && (
        <span className={cn("flex items-center gap-2 rounded-full px-3.5 py-2 text-sm font-medium shadow-lg",
          online ? "bg-ok text-background" : "bg-foreground text-background")}>
          {online ? <Wifi className="size-4" aria-hidden="true" /> : <WifiOff className="size-4" aria-hidden="true" />}
          {online ? "Connexion rétablie" : "Hors connexion · envoi impossible"}
        </span>
      )}
    </div>
  );
}

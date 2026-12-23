// The frame of every signed-in page (DESIGN D-76, the model: PHOVA Rapports, ui-practices P10, P11, P14): a header across
// the window (the brand, the home button and the search in the middle, the notifications, the theme and the account), a
// left menu grouped by section under it, and the page beside. Below the lg breakpoint (a phone, a tablet held upright)
// the pages are icons in a bar at the bottom of the screen instead (PhoneNav.jsx).
// The left menu can be reduced to its icons, which the browser remembers.
// A role with a single page (SUPER_ADMIN) has nothing to navigate: no menu, no bar, no search.
import { useEffect, useId, useState } from "react";
import { Link, useLocation, useNavigate } from "react-router-dom";
import { House, LogOut, PanelLeftClose, PanelLeftOpen } from "lucide-react";
import { cn } from "@/lib/utils";
import { Tooltip, TooltipContent, TooltipProvider, TooltipTrigger } from "@/components/ui/tooltip";
import { useAuth } from "./AuthContext";
import { ThemeToggle } from "./ThemeToggle";
import NotificationBell from "./NotificationBell";
import HeaderSearch, { SearchShortcut } from "./HeaderSearch";
import PhoneNav from "./PhoneNav";
import AppLogo, { APP_NAME } from "./AppLogo";
import { useTodoCounts } from "./todoCounts";
import { NAV_LINKS, NAV_SECTIONS, ROLE_LABEL, homeFor, tabsFor } from "./roleTabs";

// the reduced menu is remembered on the computer; a browser that blocks its storage opens it every time
const MENU_KEY = "formation-app.menu";
const readReduced = () => { try { return localStorage.getItem(MENU_KEY) === "reduced"; } catch { return false; } };
const writeReduced = (reduced) => { try { localStorage.setItem(MENU_KEY, reduced ? "reduced" : "open"); } catch { /* not remembered */ } };
const MAC = /Mac|iPhone|iPad/.test(navigator.platform);

const itemClass = "group relative flex h-11 w-full items-center gap-3 rounded-md px-3 text-[15px] outline-none transition-colors focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-ring";
// the header's icon buttons: 44 px high for a finger, as wide as a phone has room for (tap-row, tap-icon: index.css)
const iconButton = "tap-icon flex size-10 shrink-0 items-center justify-center rounded-sm text-muted-foreground outline-none hover:bg-accent hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring lg:size-9";

// the reduced menu's names, beside the icons; show: false, the name is already written
const Named = ({ show, name, children }) => (show
  ? (
    <Tooltip>
      <TooltipTrigger asChild>{children}</TooltipTrigger>
      <TooltipContent side="right" sideOffset={10} className="text-sm font-medium">{name}</TooltipContent>
    </Tooltip>
  ) : children);

// count: what waits on that page, at the end of the line, on the icon when reduced (todoCounts.js)
function NavItem({ page, active, count = 0, reduced }) {
  const { to, label, icon: Icon } = NAV_LINKS[page];
  const isActive = active === page;
  return (
    <li>
      <Named show={reduced} name={count > 0 ? `${label} (${count})` : label}>
        <Link to={to} aria-current={isActive ? "page" : undefined}
          className={cn(itemClass, isActive ? "bg-primary/15 font-semibold text-foreground" : "text-foreground/85 hover:bg-accent hover:text-foreground")}>
          {/* the active page's rail sits on the menu's edge */}
          {isActive && <span className="absolute inset-y-2 -left-3 w-1 rounded-r-full bg-primary" aria-hidden="true" />}
          <Icon aria-hidden="true" className={cn("size-6 shrink-0 transition-colors", isActive ? "text-primary" : "text-foreground/75 group-hover:text-foreground")} />
          <span className={cn("flex-1 truncate", reduced && "sr-only")}>{label}</span>
          {count > 0 && (
            <span className={cn("flex items-center justify-center rounded-full bg-warn font-data font-bold tabular-nums text-background",
              reduced ? "absolute right-0.5 top-0.5 h-4 min-w-4 px-1 text-[10px] ring-2 ring-card" : "h-5 min-w-5 px-1.5 text-xs")}>
              {count > 99 ? "99+" : count}<span className="sr-only"> en attente</span>
            </span>
          )}
        </Link>
      </Named>
    </li>
  );
}

// counts: page → number; reduced, onReduce: the icons alone, and what changes it
function Sidebar({ active, counts, reduced, onReduce }) {
  const { user } = useAuth();
  const tabs = tabsFor(user?.role);
  const navId = useId();
  const ReduceIcon = reduced ? PanelLeftOpen : PanelLeftClose;
  const reduceLabel = reduced ? "Agrandir le menu" : "Réduire le menu";
  const shortcut = MAC ? "⌘B" : "Ctrl+B";
  return (
    <TooltipProvider delayDuration={100}>
      <div className="flex h-full flex-col border-r border-border bg-card font-ui text-foreground">
        {/* the groups are told apart by a line; their names are for screen readers. On a short window (a small laptop) they
            sit closer, so that a trainer's ten pages show without scrolling at 1024 x 640 */}
        <nav id={navId} className="flex-1 divide-y divide-border overflow-y-auto overscroll-contain px-3 py-1" aria-label="Navigation principale">
          {NAV_SECTIONS.map(({ title, pages }) => {
            const shown = pages.filter((page) => tabs.includes(page));
            if (shown.length === 0) return null;
            return (
              <ul key={title} aria-label={title} className="space-y-1 py-3 [@media(max-height:700px)]:space-y-0 [@media(max-height:700px)]:py-1.5">
                {shown.map((page) => <NavItem key={page} page={page} active={active} reduced={reduced} count={counts[page]} />)}
              </ul>
            );
          })}
        </nav>
        <div className="border-t border-border p-3">
          <Named show={reduced} name={`${reduceLabel} (${shortcut})`}>
            <button type="button" onClick={onReduce} aria-expanded={!reduced} aria-controls={navId} aria-keyshortcuts={MAC ? "Meta+B" : "Control+B"}
              className={cn(itemClass, "text-muted-foreground hover:bg-accent hover:text-foreground")}>
              <ReduceIcon className="size-6 shrink-0" aria-hidden="true" />
              <span className={cn("flex-1 truncate text-left", reduced && "sr-only")}>{reduceLabel}</span>
              {!reduced && <kbd className="font-data text-[11px] text-subtle" aria-hidden="true">{shortcut}</kbd>}
            </button>
          </Named>
        </div>
      </div>
    </TooltipProvider>
  );
}

// the mark and the app's name; the mark alone on the narrowest phones
function Brand() {
  const { user } = useAuth();
  return (
    <Link to={homeFor(user?.role)} aria-label={`${APP_NAME}, accueil`}
      className="flex min-h-11 min-w-0 items-center gap-2.5 rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-ring">
      <AppLogo className="size-8" />
      <span className="min-w-0 leading-tight max-[359px]:hidden">
        <span className="block truncate text-sm font-semibold text-foreground">{APP_NAME}</span>
        <span className="block font-data text-[10px] uppercase tracking-[0.14em] text-subtle max-sm:hidden">Formation</span>
      </span>
    </Link>
  );
}

function AccountMenu() {
  const { user, logout } = useAuth();
  const navigate = useNavigate();
  const { pathname } = useLocation();
  const initial = (user?.email?.[0] ?? ROLE_LABEL[user?.role]?.[0] ?? "?").toUpperCase();
  return (
    <>
      {/* "Mon compte": the person's identity and password (Account.jsx) */}
      <Link to="/compte" title={user?.email ? `Mon compte : ${user.email}` : "Mon compte"} aria-label="Mon compte" aria-current={pathname === "/compte" ? "page" : undefined}
        className="tap-icon flex h-10 min-w-10 shrink-0 items-center justify-center gap-2.5 rounded-full outline-none hover:opacity-80 focus-visible:ring-2 focus-visible:ring-ring">
        <span className="flex size-8 shrink-0 items-center justify-center rounded-full bg-primary text-sm font-bold text-primary-foreground" aria-hidden="true">{initial}</span>
        {/* beside the search there is room for the name on a wide screen only */}
        <span className="hidden max-w-[14rem] pr-2 leading-tight 2xl:block">
          {/* after a page reload the session only knows the role, not the email */}
          {user?.email && <span className="block truncate text-sm font-medium text-foreground">{user.email}</span>}
          <span className={cn("block", user?.email ? "font-data text-[10px] uppercase tracking-[0.14em] text-subtle" : "text-sm font-medium text-foreground")}>
            {ROLE_LABEL[user?.role] ?? user?.role}
          </span>
        </span>
      </Link>
      <button type="button" onClick={() => logout().then(() => navigate("/login"))} aria-label="Se déconnecter" title="Se déconnecter" className={iconButton}>
        <LogOut className="size-[18px]" aria-hidden="true" />
      </button>
    </>
  );
}

function HomeButton() {
  const { user } = useAuth();
  const { pathname } = useLocation();
  const home = homeFor(user?.role);
  const atHome = pathname === home;
  return (
    <Link to={home} aria-label="Accueil" title="Accueil" aria-current={atHome ? "page" : undefined}
      className={cn("flex size-11 shrink-0 items-center justify-center rounded-full bg-secondary outline-none transition-colors hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring",
        atHome ? "text-primary" : "text-muted-foreground")}>
      <House className="size-5" aria-hidden="true" />
    </Link>
  );
}

export default function AppShell({ active, contentClass, children }) {
  const { user } = useAuth();
  const counts = useTodoCounts();
  const navigates = tabsFor(user?.role).length > 1;
  const [reduced, setReduced] = useState(readReduced);
  const toggleReduced = () => { writeReduced(!reduced); setReduced(!reduced); };

  // Ctrl+B (⌘B on a Mac), where the menu shows (Tailwind's lg)
  useEffect(() => {
    if (!navigates) return undefined;
    const onKey = (e) => {
      if (e.key?.toLowerCase() !== "b" || !(MAC ? e.metaKey : e.ctrlKey) || e.shiftKey || e.altKey || !window.matchMedia("(min-width: 1024px)").matches) return;
      e.preventDefault();
      if (e.repeat) return;
      writeReduced(!reduced);
      setReduced(!reduced);
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [reduced, navigates]);

  return (
    <div lang="fr" className="min-h-screen bg-background font-ui text-foreground">
      {/* 4rem high: what sticks under it on the pages counts on it (DeskTable, AttemptPage, ExamEditor) */}
      <header className="sticky top-0 z-30 flex h-16 items-center justify-between gap-2 border-b border-border bg-background/85 px-4 backdrop-blur sm:px-6 md:gap-4 lg:pl-5 print:hidden">
        <div className="flex min-w-0 flex-1 items-center pointer-coarse:max-md:flex-initial md:min-w-fit"><Brand /></div>
        {navigates && (
          <div className="hidden min-w-0 items-center gap-2 md:flex md:shrink md:grow-0 md:basis-[33rem]">
            <HomeButton />
            <HeaderSearch />
          </div>
        )}
        <div className="tap-row flex shrink-0 items-center justify-end sm:gap-1.5 md:flex-1">
          {navigates && <SearchShortcut className={cn(iconButton, "md:hidden")} />}
          <NotificationBell className={iconButton} />
          <ThemeToggle className={iconButton} />
          <span className="mx-1 hidden h-6 w-px bg-border sm:block" aria-hidden="true" />
          <AccountMenu />
        </div>
      </header>

      {navigates && (
        <aside className={cn("fixed bottom-0 left-0 top-16 z-20 hidden lg:block print:hidden", reduced ? "w-[4.5rem]" : "w-64")}>
          <Sidebar active={active} counts={counts} reduced={reduced} onReduce={toggleReduced} />
        </aside>
      )}

      <div className={cn(navigates && (reduced ? "lg:pl-[4.5rem]" : "lg:pl-64"))}>
        {/* under lg, the page ends with room for the bar */}
        <main className={cn("px-4 py-6 sm:px-6 lg:py-8", navigates && "max-lg:pb-[calc(5.5rem+env(safe-area-inset-bottom))]", contentClass)}>{children}</main>
      </div>
      {navigates && <PhoneNav active={active} counts={counts} />}
    </div>
  );
}

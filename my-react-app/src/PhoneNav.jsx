// The phone's navigation (ui-practices P10, DESIGN D-76): the role's pages in a bar fixed at the bottom of the screen,
// where a computer has the left menu (AppShell.jsx). Icons only; the current page's icon sits in a pill with its name. A
// role with more pages than places gets « Plus » as the last one: a sheet with the others, named; when the current page
// is one of them, « Plus » is the pill that names it. The bar steps aside while the keyboard is open (index.css).
import { useState } from "react";
import { Link } from "react-router-dom";
import { Ellipsis, X } from "lucide-react";
import { cn } from "@/lib/utils";
import { Sheet, SheetClose, SheetContent, SheetTitle } from "@/components/ui/sheet";
import { useAuth } from "./AuthContext";
import { useMinWidth } from "./useMinWidth";
import { NAV_LINKS, tabsFor } from "./roleTabs";

const Count = ({ value, className }) => value > 0 && (
  <span className={cn("absolute flex h-4 min-w-4 items-center justify-center rounded-full bg-warn px-1 font-data text-[10px] font-bold leading-none tabular-nums text-background ring-2 ring-card", className)}>
    {value > 99 ? "99+" : value}<span className="sr-only"> en attente</span>
  </span>
);

const slotClass = (current) => cn(
  "relative flex h-11 min-w-11 items-center justify-center gap-1.5 rounded-full outline-none transition-colors focus-visible:ring-2 focus-visible:ring-ring",
  current ? "bg-primary/15 px-3 text-primary-ink" : "w-full text-foreground/75 active:bg-accent",
);

// what a place shows: the icon, with the name when it is the current page (a screen reader always gets the name)
const Slot = ({ icon: Icon, label, current, count }) => <>
  <Icon className="size-6 shrink-0" aria-hidden="true" />
  <span className={current ? "truncate text-[13px] font-semibold" : "sr-only"}>{label}</span>
  <Count value={count} className="right-0 top-0" />
</>;

// counts: page → number, as the left menu's
// data-bottom-bar: what sits at the bottom of the screen counts on the bar (--bottom-bar, index.css)
export default function PhoneNav({ active, counts = {} }) {
  const { user } = useAuth();
  const [open, setOpen] = useState(false);
  const places = useMinWidth(640) ? 8 : 5;
  const pages = tabsFor(user?.role);
  const inBar = pages.length > places ? pages.slice(0, places - 1) : pages;
  const others = pages.slice(inBar.length);
  const inOthers = others.includes(active);
  const nameOf = (page) => NAV_LINKS[page].short ?? NAV_LINKS[page].label;

  return (
    <>
      <nav aria-label="Navigation principale" data-hide-on-keyboard data-bottom-bar
        className="fixed inset-x-0 bottom-0 z-20 border-t border-border bg-card pb-[env(safe-area-inset-bottom)] font-ui lg:hidden print:hidden">
        <ul className="mx-auto flex h-16 max-w-2xl items-center justify-around gap-1 px-2">
          {inBar.map((page) => {
            const { to, icon } = NAV_LINKS[page];
            const current = active === page;
            return (
              <li key={page} className={current ? "min-w-0" : "shrink-0"}>
                <Link to={to} aria-current={current ? "page" : undefined} className={slotClass(current)}>
                  <Slot icon={icon} label={nameOf(page)} current={current} count={counts[page]} />
                </Link>
              </li>
            );
          })}
          {others.length > 0 && (
            <li className={inOthers ? "min-w-0" : "shrink-0"}>
              <button type="button" onClick={() => setOpen(true)} aria-haspopup="dialog" aria-expanded={open}
                aria-label={inOthers ? `Plus de pages (${NAV_LINKS[active].label})` : "Plus de pages"} className={cn(slotClass(inOthers), "max-w-full")}>
                <Slot icon={inOthers ? NAV_LINKS[active].icon : Ellipsis} label={inOthers ? nameOf(active) : "Plus"} current={inOthers}
                  count={inOthers ? counts[active] : others.reduce((sum, page) => sum + (counts[page] ?? 0), 0)} />
              </button>
            </li>
          )}
        </ul>
      </nav>

      <Sheet open={open} onOpenChange={setOpen}>
        <SheetContent side="bottom" showCloseButton={false} aria-describedby={undefined} lang="fr"
          className="gap-1 rounded-t-xl border-border bg-card px-3 pb-[calc(1rem+env(safe-area-inset-bottom))] pt-2 font-ui text-foreground data-[state=open]:duration-200 motion-reduce:animate-none">
          <div className="flex items-center justify-between pl-2">
            <SheetTitle className="text-sm">Autres pages</SheetTitle>
            <SheetClose aria-label="Fermer"
              className="flex size-11 items-center justify-center rounded-full text-muted-foreground outline-none hover:bg-accent focus-visible:ring-2 focus-visible:ring-ring">
              <X className="size-5" aria-hidden="true" />
            </SheetClose>
          </div>
          <ul className="mx-auto grid w-full max-w-2xl grid-cols-3 gap-2 sm:grid-cols-4">
            {others.map((page) => {
              const { to, label, icon: Icon } = NAV_LINKS[page];
              const current = active === page;
              return (
                <li key={page}>
                  <Link to={to} onClick={() => setOpen(false)} aria-current={current ? "page" : undefined}
                    className={cn("flex h-20 flex-col items-center justify-center gap-1.5 rounded-lg px-1 text-center text-[13px] outline-none focus-visible:ring-2 focus-visible:ring-ring",
                      current ? "bg-primary/15 font-semibold text-primary-ink" : "text-foreground/85 active:bg-accent")}>
                    <span className="relative">
                      <Icon className="size-6" aria-hidden="true" />
                      <Count value={counts[page]} className="-right-3 -top-2" />
                    </span>
                    <span className="line-clamp-2 leading-tight">{label}</span>
                  </Link>
                </li>
              );
            })}
          </ul>
        </SheetContent>
      </Sheet>
    </>
  );
}

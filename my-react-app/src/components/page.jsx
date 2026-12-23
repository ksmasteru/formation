// The pages' common parts: header, way back, loading list, error banner, empty state.
// They wear the app's theme (index.css): hairline panels, color kept for status.
import { Link } from "react-router-dom";
import { ArrowLeft } from "lucide-react";
import { NAV_LINKS } from "../roleTabs";

// a page's title, with its menu icon (page: its key in NAV_LINKS), one short sentence that says what it holds, and its
// main actions beside them, visible on arrival (the model, DESIGN D-76)
export const PageHeader = ({ page, title, subtitle, children }) => {
    const Icon = NAV_LINKS[page]?.icon;
    return (
        <header className="flex flex-wrap items-start justify-between gap-x-6 gap-y-3">
            <div className="min-w-0">
                <h1 className="flex items-center gap-2 text-xl font-semibold tracking-tight text-foreground">
                    {Icon && <Icon className="size-5 shrink-0 text-primary" aria-hidden="true" />}
                    <span className="min-w-0 break-words">{title}</span>
                </h1>
                {subtitle && <p className="mt-1 text-sm text-muted-foreground">{subtitle}</p>}
            </div>
            {children && <div className="flex flex-wrap items-center gap-2">{children}</div>}
        </header>
    );
};

// above a page opened from a list
export const BackLink = ({ to, children }) => (
    <Link to={to} className="mb-3 inline-flex items-center gap-1 rounded-sm text-sm text-muted-foreground outline-none hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring">
        <ArrowLeft className="size-4" aria-hidden="true" />{children}
    </Link>
);

export const ListSkeleton = () => (
    <ul className="space-y-2" role="status" aria-label="Chargement">
        {[0, 1, 2].map((i) => (
            <li key={i} className="h-16 animate-pulse rounded-md bg-foreground/[0.06]" style={{ animationDelay: `${i * 120}ms` }} />
        ))}
    </ul>
);

export const ErrorBanner = ({ message, onRetry }) => (
    <div role="alert" className="flex items-start justify-between gap-3 rounded-md border border-crit/30 bg-crit/10 px-3 py-2 text-sm text-crit">
        <p>{message}</p>
        {onRetry && (
            <button type="button" onClick={onRetry}
                className="shrink-0 rounded-sm font-medium underline outline-none hover:no-underline focus-visible:ring-2 focus-visible:ring-ring">
                Réessayer
            </button>
        )}
    </div>
);

export const EmptyState = ({ icon, title, hint }) => (
    <div className="flex flex-col items-center justify-center rounded-md border border-dashed border-border px-6 py-12 text-center">
        <div className="flex size-11 items-center justify-center rounded-full bg-primary/10 text-2xl text-primary">
            {icon}
        </div>
        <p className="mt-4 text-sm font-medium text-foreground">{title}</p>
        <p className="mt-1 max-w-sm text-sm text-muted-foreground">{hint}</p>
    </div>
);

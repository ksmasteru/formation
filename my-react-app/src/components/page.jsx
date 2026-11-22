// The pages' common parts: header, loading list, error banner, one-off notice, empty state.
// They wear the app's theme (index.css): hairline panels, color kept for status.

export const PageHeader = ({ title, subtitle }) => (
    <header>
        <h1 className="text-xl font-semibold tracking-tight text-foreground">{title}</h1>
        {subtitle && <p className="mt-1 text-sm text-muted-foreground">{subtitle}</p>}
    </header>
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

// a one-off confirmation passed through navigation state ("Le compte de … est supprimé.")
export const Notice = ({ children }) => (
    <p role="status" className="mt-6 rounded-md border border-ok/30 bg-ok/10 px-3 py-2 text-sm text-ok">
        {children}
    </p>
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

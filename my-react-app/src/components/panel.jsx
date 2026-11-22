// The app's small layout parts: the micro-label and a panel's loading and error states. Generic: the domain-specific instruments live next to their pages.
import { CircleAlert, RotateCw } from "lucide-react";
import { cn } from "@/lib/utils";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";

export const MicroLabel = ({ as: Tag = "p", className, children }) => (
    <Tag className={cn("font-data text-[10px] font-medium uppercase tracking-[0.14em] text-subtle", className)}>{children}</Tag>
);

// ---- the panels' states ----

export function PanelSkeleton({ rows = 4, className }) {
    return (
        <div className={cn("space-y-2 p-4", className)} role="status" aria-label="Chargement">
            {Array.from({ length: rows }, (_, i) => (
                <Skeleton key={i} className="h-9 rounded-sm bg-foreground/[0.06]" style={{ animationDelay: `${i * 120}ms` }} />
            ))}
        </div>
    );
}

export function PanelError({ message, onRetry, className }) {
    return (
        <div role="alert" className={cn("flex flex-col items-center justify-center gap-2 px-6 py-10 text-center", className)}>
            <span className="flex size-9 items-center justify-center rounded-full bg-crit/10">
                <CircleAlert className="size-4 text-crit" aria-hidden="true" />
            </span>
            <p className="mt-1 text-sm font-medium text-foreground">Indisponible</p>
            <p className="max-w-xs text-xs text-muted-foreground">{message}</p>
            {onRetry && (
                <Button variant="outline" size="sm" className="mt-2" onClick={onRetry}>
                    <RotateCw aria-hidden="true" /> Réessayer
                </Button>
            )}
        </div>
    );
}

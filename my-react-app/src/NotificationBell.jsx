// The notifications (DESIGN.md D-60), in the header, for every member of a formation: the unread count, checked every 30 s
// while the page is visible and when the window comes back; a panel with the latest notifications;
// opening one marks it read and goes to its page.
//
//   count ← GET  /api/v1/notifications/unread    { unread }
//   list  ← GET  /api/v1/notifications           { unread, items: [{ id, type, title, body, link, count, createdAt, read }] }
//   read  → POST /api/v1/notifications/{id}/read, POST /api/v1/notifications/read-all
import { useCallback, useEffect, useState } from "react";
import { useNavigate } from "react-router-dom";
import { BookOpen, CheckCheck, ClipboardCheck, ClipboardList, FileWarning, GraduationCap, Inbox, Megaphone, Send, TrendingUp } from "lucide-react";
import { Sheet, SheetContent, SheetDescription, SheetHeader, SheetTitle } from "@/components/ui/sheet";
import { Button } from "@/components/ui/button";
import { apiClient } from "./apiClient";
import { useAuth } from "./AuthContext";
import { cn } from "@/lib/utils";

const POLL_MS = 30_000;

const ICON = {
    EXAM_PUBLISHED: ClipboardList,
    COPY_GRADED: GraduationCap,
    SCORE_CHANGED: TrendingUp,
    COPIES_SENT: Send,
    READING_DONE: ClipboardCheck,
    READING_FAILED: FileWarning,
    COURSE_ADDED: BookOpen,
    ANNOUNCEMENT: Megaphone,
};

const rtf = new Intl.RelativeTimeFormat("fr", { numeric: "auto" });
// "il y a 5 minutes", "hier"…
function ago(iso) {
    const s = (Date.now() - new Date(iso).getTime()) / 1000;
    if (s < 60) return "à l'instant";
    if (s < 3600) return rtf.format(-Math.round(s / 60), "minute");
    if (s < 86400) return rtf.format(-Math.round(s / 3600), "hour");
    return rtf.format(-Math.round(s / 86400), "day");
}

export default function NotificationBell({ className }) {
    const { user } = useAuth();
    const navigate = useNavigate();
    const [unread, setUnread] = useState(0);
    const [open, setOpen] = useState(false);
    const [items, setItems] = useState(null);
    // the SUPER_ADMIN has no formation; a student who must first choose a password gets 403s until then
    const active = Boolean(user) && user.role !== "SUPER_ADMIN" && !user.mustChangePassword;

    const count = useCallback(() => {
        if (document.visibilityState !== "visible") return;
        apiClient.get("/api/v1/notifications/unread").then((r) => setUnread(r.data.unread)).catch(() => {});
    }, []);
    useEffect(() => {
        if (!active) return undefined;
        count();
        const t = setInterval(count, POLL_MS);
        window.addEventListener("focus", count);
        return () => { clearInterval(t); window.removeEventListener("focus", count); };
    }, [active, count]);

    const load = useCallback(() => apiClient.get("/api/v1/notifications")
        .then((r) => { setItems(r.data.items); setUnread(r.data.unread); })
        .catch(() => setItems([])), []);
    useEffect(() => { if (open) load(); }, [open, load]);

    const openOne = async (n) => {
        setOpen(false);
        if (!n.read) {
            setUnread((u) => Math.max(0, u - 1));
            apiClient.post(`/api/v1/notifications/${n.id}/read`).catch(() => {});
        }
        if (n.link) navigate(n.link);
    };
    const readAll = async () => {
        await apiClient.post("/api/v1/notifications/read-all").catch(() => {});
        setUnread(0);
        setItems((list) => list?.map((n) => ({ ...n, read: true })) ?? list);
    };

    if (!active) return null;
    return (
        <>
            <button type="button" onClick={() => setOpen(true)} className={cn("relative", className)}
                aria-label={unread ? `Notifications : ${unread} non lue${unread > 1 ? "s" : ""}` : "Notifications"} title="Notifications">
                <Inbox className="size-[18px]" aria-hidden="true" />
                {unread > 0 && (
                    <span className="absolute right-0 top-0 flex h-4 min-w-4 items-center justify-center rounded-full bg-primary px-1 font-data text-[10px] font-bold leading-none text-primary-foreground" aria-hidden="true">
                        {unread > 9 ? "9+" : unread}
                    </span>
                )}
            </button>
            <Sheet open={open} onOpenChange={setOpen}>
                <SheetContent className="w-full gap-0 overflow-y-auto font-ui sm:max-w-md">
                    <SheetHeader className="border-b">
                        <SheetTitle>Notifications</SheetTitle>
                        <SheetDescription>{unread ? `${unread} non lue${unread > 1 ? "s" : ""}` : "Tout est lu."}</SheetDescription>
                        {unread > 0 && (
                            <Button variant="ghost" size="sm" className="w-fit" onClick={readAll}><CheckCheck aria-hidden="true" />Tout marquer comme lu</Button>
                        )}
                    </SheetHeader>
                    {items === null && <p className="px-4 py-6 text-sm text-muted-foreground">Chargement…</p>}
                    {items?.length === 0 && <p className="px-4 py-6 text-sm text-muted-foreground">Aucune notification pour l'instant.</p>}
                    <ul className="divide-y">
                        {items?.map((n) => {
                            const Icon = ICON[n.type] ?? Inbox;
                            return (
                                <li key={n.id}>
                                    <button type="button" onClick={() => openOne(n)}
                                        className={cn("flex w-full gap-3 px-4 py-3 text-left outline-none hover:bg-accent focus-visible:bg-accent", !n.read && "bg-primary/[0.05]")}>
                                        <Icon className={cn("mt-0.5 size-4 shrink-0", n.read ? "text-muted-foreground" : "text-primary")} aria-hidden="true" />
                                        <span className="min-w-0 flex-1">
                                            <span className={cn("block text-sm text-foreground", !n.read && "font-semibold")}>{n.title}</span>
                                            {n.body && <span className="mt-0.5 block text-sm text-muted-foreground">{n.body}</span>}
                                            <span className="mt-1 block text-xs text-subtle">{ago(n.createdAt)}</span>
                                        </span>
                                        {!n.read && <span className="mt-1.5 size-2 shrink-0 rounded-full bg-primary" aria-label="non lue" />}
                                    </button>
                                </li>
                            );
                        })}
                    </ul>
                    <div className="border-t px-4 py-3">
                        <button type="button" onClick={() => { setOpen(false); navigate("/annonces"); }}
                            className="inline-flex items-center gap-2 text-sm font-medium text-primary hover:underline">
                            <Megaphone className="size-4" aria-hidden="true" />Toutes les annonces
                        </button>
                    </div>
                </SheetContent>
            </Sheet>
        </>
    );
}

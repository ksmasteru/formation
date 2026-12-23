// The window's width, followed as it changes: true from `px` wide. For the pages laid out differently on a computer
// (ui-practices P12, DESIGN D-76); what only changes size uses Tailwind's breakpoints.
import { useSyncExternalStore } from "react";

export const DESK = 1280;   // Tailwind's xl: the menu and two panes fit

export const useMinWidth = (px) => {
    const query = `(min-width: ${px}px)`;
    return useSyncExternalStore(
        (changed) => {
            const media = window.matchMedia(query);
            media.addEventListener("change", changed);
            return () => media.removeEventListener("change", changed);
        },
        () => window.matchMedia(query).matches,
    );
};

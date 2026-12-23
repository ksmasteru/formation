// « C'est fait », said the same way everywhere (ui-practices P9, DESIGN D-76): a message at the bottom of the screen (the
// Toaster of App.jsx) that stays long enough to be read: 4 s for a few words, up to 12 s for two sentences.
import { toast } from "sonner";

export const done = (message, options) => toast.success(message, {
  duration: Math.min(12000, Math.max(4000, 1500 + (message.length + (options?.description?.length ?? 0)) * 75)),
  ...options,
});

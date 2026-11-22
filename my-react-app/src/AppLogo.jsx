import { GraduationCap } from "lucide-react";

// The app's mark: a graduation cap on the accent. size: the square's Tailwind size class.
export const APP_NAME = "formation-app";

export default function AppLogo({ className = "size-8" }) {
  return (
    <span aria-hidden="true" className={`inline-flex shrink-0 items-center justify-center rounded-md bg-primary text-primary-foreground ${className}`}>
      <GraduationCap className="size-3/5" />
    </span>
  );
}

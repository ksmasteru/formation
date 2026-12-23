import AppShell from "./AppShell";

// kept here too: the login page imports it from this file
export { ThemeToggle } from "./ThemeToggle";

// Every signed-in page: the frame (AppShell.jsx) and the page's column, 1600 px at most (ui-practices P12, DESIGN D-76).
// The pages use that width themselves: tables, two panes, or a narrower column for long text.
// active: the current page's key in NAV_LINKS (roleTabs.js), or "account"
export default function Layout({ active, children }) {
  return <AppShell active={active} contentClass="mx-auto max-w-[1600px]">{children}</AppShell>;
}

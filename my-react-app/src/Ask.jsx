import Layout from "./Layout";
import AskChat from "./AskChat";

export default function Ask() {
  return (
    <Layout active="ask">
      {/* what is left between the header (4rem) and the bottom of the page (AppShell's margins, and the phone's bar) */}
      <div className="h-[calc(100dvh-4rem-1.5rem-5.5rem-env(safe-area-inset-bottom))] min-h-80 lg:h-[calc(100dvh-8rem)]">
        <AskChat />
      </div>
    </Layout>
  );
}

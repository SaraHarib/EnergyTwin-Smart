import type { ReactNode } from "react";
export const metadata={title:"EnergyTwin Smart",description:"EnergyTwin foundation"};
export default function Layout({children}:{children:ReactNode}){return <html lang="fr"><body style={{fontFamily:"Arial",maxWidth:900,margin:"50px auto",padding:"0 20px"}}>{children}</body></html>}

/* 演示构建期剥离宿主令牌门卫（ui/index.html 内联脚本）：它会把没有 QuoteHub
   令牌的访客 replace 到私有 SSO，公网演示站（GitHub Pages 点开即玩）因此永远
   进不去。只删含 quotehub-auth 的那一个 <script> 块；主题首帧脚本等其他内联块
   原样保留。服务端/宿主构建（vite.config.ts）不引用本函数，门卫行为不变。 */
export function stripHostGate(html: string): string {
  return html.replace(/<script>[\s\S]*?<\/script>/g, block =>
    block.includes('quotehub-auth') ? '' : block);
}

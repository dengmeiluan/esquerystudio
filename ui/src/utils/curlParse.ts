/* W6：curl 命令 → {method,path,body} 纯函数。仅解析形态（不校验语义）；识别不了返回 null（调用方提示不动手）。 */
type ParsedCurl = { method: string; path: string; body: string };

/** 带独立参数值的常见 curl 选项（连写或 --opt=val 形式本身已是单 token，不进入此表跳过下一项）。 */
const VALUE_FLAGS = new Set([
  '-H', '--header', '-u', '--user', '-A', '--user-agent', '-e', '--referer', '--oauth2-bearer',
  '--cacert', '--capath', '-E', '--cert', '--cert-type', '--key', '--key-type', '--pass',
  '--pinnedpubkey', '--ciphers', '--tls-max',
  '-m', '--max-time', '--connect-timeout', '--retry', '--retry-delay', '--retry-max-time',
  '--max-redirs', '--limit-rate',
  '-x', '--proxy', '-U', '--proxy-user', '--noproxy', '--resolve', '--connect-to',
  '--interface', '--dns-servers',
  '-b', '--cookie', '-c', '--cookie-jar', '-o', '--output', '-D', '--dump-header',
  '-w', '--write-out', '-F', '--form', '--form-string', '-T', '--upload-file',
  '-K', '--config', '--trace', '--trace-ascii', '--stderr',
]);

const DATA_FLAGS = new Set([
  '-d', '--data', '--data-raw', '--data-binary', '--data-ascii', '--data-urlencode', '--json',
]);

const DATA_EQ_PREFIXES = [
  '--data=', '--data-raw=', '--data-binary=', '--data-ascii=', '--data-urlencode=', '--json=',
];

/**
 * 1439：把命令结构里的换行拍平成空格，但**保留引号内的换行**（那是请求体数据）。
 * 同时支持两种续行：反斜杠续行（unix `\` + 换行）与脱字符续行（windows `^` + 换行）。
 * 引号外反斜杠转义（如 POSIX `'\''` 里的 `\'`）原样保留，不翻转引号状态。
 */
function joinLinesOutsideQuotes(text: string): string {
  let out = '';
  let quote: '"' | "'" | null = null;
  for (let i = 0; i < text.length; i++) {
    const ch = text[i];
    if (quote === '"') {
      if (ch === '\\' && i + 1 < text.length) { out += ch + text[++i]; continue; }
      if (ch === '"') quote = null;
      out += ch;
      continue;
    }
    if (quote === "'") {
      if (ch === "'") quote = null;
      out += ch;
      continue;
    }
    if ((ch === '\\' || ch === '^') && (text[i + 1] === '\n' || text[i + 1] === '\r')) {
      if (text[i + 1] === '\r' && text[i + 2] === '\n') i += 2;
      else i += 1;
      out += ' ';
      continue;
    }
    if (ch === '\\' && i + 1 < text.length) {
      out += ch + text[++i];
      continue;
    }
    if (ch === '"' || ch === "'") { quote = ch; out += ch; continue; }
    if (ch === '\r') { if (text[i + 1] === '\n') i++; out += ' '; continue; }
    if (ch === '\n') { out += ' '; continue; }
    out += ch;
  }
  return out;
}

/**
 * 字符级 POSIX shell 分词器：统一引号状态判定、相邻引号段拼接（如 `'\''`）与转义还原。
 * 双引号内仅还原 \ " $ `（与 POSIX shell 及 codegen.toCurl 口径一致）；单引号内无转义；
 * 引号外 `\` 转义下一字符。返回分词结果及未闭合引号类型（'' = 配平）。
 */
function tokenizeShell(s: string): { tokens: string[]; unclosed: '"' | "'" | '' } {
  const tokens: string[] = [];
  let buf = '';
  let hasToken = false;
  let quote: '"' | "'" | null = null;

  for (let i = 0; i < s.length; i++) {
    const ch = s[i];
    if (quote === "'") {
      if (ch === "'") quote = null;
      else buf += ch;
      continue;
    }
    if (quote === '"') {
      if (ch === '\\' && i + 1 < s.length) {
        const next = s[i + 1];
        if (next === '"' || next === '\\' || next === '$' || next === '`') {
          buf += next;
          i++;
        } else {
          buf += ch;
        }
        continue;
      }
      if (ch === '"') quote = null;
      else buf += ch;
      continue;
    }
    if (/\s/.test(ch)) {
      if (hasToken) {
        tokens.push(buf);
        buf = '';
        hasToken = false;
      }
      continue;
    }
    hasToken = true;
    if (ch === "'" || ch === '"') {
      quote = ch;
      continue;
    }
    if (ch === '\\' && i + 1 < s.length) {
      buf += s[++i];
      continue;
    }
    buf += ch;
  }

  if (hasToken) tokens.push(buf);
  return { tokens, unclosed: quote ?? '' };
}

/** 1439：curl 导入前的就地诊断（纯函数，返回空串=可导入）。与 parseCurl 同一份还原口径。 */
export function diagnoseCurl(text: string): string {
  const flat = (text || '').trim();
  if (!flat) return '未粘贴任何内容——请粘贴完整 curl 命令';
  const one = joinLinesOutsideQuotes(flat).trim();
  if (!/^curl(\s|$)/i.test(one)) return '不是 curl 命令——须以 curl 开头，如 curl -X GET \'http://es:9200/_cat/indices\'';
  const { unclosed } = tokenizeShell(one);
  if (unclosed === '"') return '双引号未闭合——检查 URL 或 -d 请求体的成对引号';
  if (unclosed === "'") return '单引号未闭合——检查 URL 或 -d 请求体的成对引号';
  if (!parseCurl(text)) return '未找到 URL——curl 后必须带请求地址（协议+主机+路径），如 http://es:9200/_cluster/health';
  return '';
}

export function parseCurl(text: string): ParsedCurl | null {
  if (!text) return null;
  /* 1439：只在**引号外**拍平换行。此前无条件 replace(/\r?\n/g,' ')，会把多行 JSON 体
     （`-d "{ ... }"`）里的真实换行也压成空格——body 从此与原始请求不一致，
     而用户正是拿这条命令去别处复跑。引号内的换行是数据，必须原样保留。 */
  const flat = joinLinesOutsideQuotes(text).trim();
  if (!/^curl\s/i.test(flat)) return null;
  const { tokens, unclosed } = tokenizeShell(flat);
  if (unclosed) return null;
  let method = '';
  let url = '';
  let body = '';
  let headFlag = false;
  let endOfFlags = false;
  for (let i = 1; i < tokens.length; i++) {
    const t = tokens[i];
    if (!endOfFlags && t === '--') { endOfFlags = true; continue; }
    if (!endOfFlags) {
      if (t === '-X' || t === '--request') { method = (tokens[++i] || '').toUpperCase(); continue; }
      if (t.startsWith('-X') && t.length > 2) { method = t.slice(2).toUpperCase(); continue; }
      if (t.startsWith('--request=')) { method = t.slice('--request='.length).toUpperCase(); continue; }
      if (DATA_FLAGS.has(t)) { body = tokens[++i] ?? ''; continue; }
      if (t.startsWith('-d') && t.length > 2) { body = t.slice(2); continue; }
      const dataEq = DATA_EQ_PREFIXES.find(p => t.startsWith(p));
      if (dataEq) { body = t.slice(dataEq.length); continue; }
      if (t === '--url') { if (!url) url = tokens[++i] || ''; continue; }
      if (t.startsWith('--url=')) { if (!url) url = t.slice('--url='.length); continue; }
      if (t === '-I' || t === '--head') { headFlag = true; continue; }
      if (VALUE_FLAGS.has(t)) { i++; continue; }
      if (t.startsWith('-')) continue;
    }
    if (!url) url = t;
  }
  if (!url) return null;
  let path = url.replace(/^https?:\/\/[^/?#]+/i, '');
  if (!path) path = '/';
  if (!path.startsWith('/')) path = '/' + path;
  if (!method) method = body ? 'POST' : (headFlag ? 'HEAD' : 'GET');
  return { method, path, body };
}

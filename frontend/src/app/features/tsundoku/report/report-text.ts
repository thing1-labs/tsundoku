/**
 * Tsundoku hl-67n.41: what may leave the browser in a problem report. The server redacts its own
 * lines too; this runs over the whole report again, since browser errors can quote anything.
 */
const RULES: [RegExp, string][] = [
  [/eyJ[\w-]{5,}\.[\w-]{5,}\.[\w-]*/g, '[token]'],
  [/(bearer|basic)\s+[\w.~+/=-]{8,}/gi, '$1 [hidden]'],
  [/(token|apikey|api_key|api-key|key|password|passwd|secret|authorization|cookie|session)("?\s*[=:]\s*"?)[^\s"&,;}]+/gi, '$1$2[hidden]'],
  [/(https?:\/\/[^\s?"']+|\/[\w./-]+)\?[^\s"']+/g, '$1?[query hidden]'],
  [/[\w.%+-]+@[\w-]+(\.[\w-]+)+/g, '[email]'],
  [/\b(\d{1,3})\.(\d{1,3})\.\d{1,3}\.\d{1,3}\b/g, '$1.$2.x.x'],
];

export function redact(text: string): string {
  return RULES.reduce((s, [re, to]) => s.replace(re, to), text);
}

/**
 * Reading data is private: unless the user leaves "include book names" on, quoted titles and
 * file paths go too. The server's log lines quote titles ('Believe Me') and paths (/books/...).
 */
export function withoutBookNames(text: string): string {
  return text
    // paths hold spaces ("Eddie Izzard/Believe Me.epub"): hide the rest of the line, not just a word
    // only library paths: "/api/v1/books/116" is an API path with an id, and stays
    .replace(/(?<![\w-])(\/books\/|\/bookdrop\/)[^\n|'"]*/g, '$1[path]')
    .replace(/'[^'\n]{1,200}'/g, '[title]')
    .replace(/"[^"\n]{1,200}"/g, '[title]');
}

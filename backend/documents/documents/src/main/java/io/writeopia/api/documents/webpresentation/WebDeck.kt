package io.writeopia.api.documents.webpresentation

/**
 * The web page of a presentation the cloud AI writes from a document. The AI only writes the
 * slides and their theme; the page around them (the 1280x720 stage that scales to the window, the
 * keys, clicks and swipes, the slide number, full screen and printing) is always this one, the
 * same as the `deck-skeleton.html` of the Claude Code plugin, so every deck behaves alike.
 */
object WebDeck {

    /** The slides the AI wrote, with its theme. */
    data class Content(val style: String, val slides: List<String>)

    fun prompt(title: String, markdown: String): String =
        """
        |You make a slide deck for the web from the document below (Markdown, titled "${title.replace("\"", "'")}").
        |
        |Plan the slides from the document only: don't invent figures, quotes or claims it doesn't make.
        |- A title slide (the document title in an <h1>, a one-line subtitle), then one slide per idea.
        |- Each slide: a short heading in an <h2> and at most 5 bullets of a few words each, or one sentence, one picture, one quote or one small table. Split a section that needs more.
        |- Pictures: only the https images the document already has, as <img src="..."> with a max-height so they fit. No other images.
        |- End with a summary or next-steps slide.
        |- Usually 6 to 15 slides.
        |- Write in the language of the document.
        |
        |The page around the slides already exists: each slide is drawn on a 1280x720 stage, as a flex column with 72px 96px of padding, centered, gap 28px.
        |Its stylesheet sets these variables, which you choose for the document: --bg (background), --fg (text), --muted (secondary text), --accent (headings and the progress bar).
        |Base sizes: h1 72px, h2 52px, p and li 30px. Keep body text at 28px or more and enough contrast.
        |
        |Answer with exactly this and nothing else (no Markdown fences, no explanations):
        |1. One <style> element: a :root rule with the four variables, optionally a font-family on body (system fonts, or a Google Fonts @import as the first line), and rules for classes you use in the slides. Style only .slide and what is inside it.
        |2. Then one <section class="slide"> element per slide, in order, never nested. Use plain HTML inside: h1, h2, h3, p, ul, ol, li, blockquote, table, img, strong, em, div and span with your classes.
        |No <script>, no event attributes, no forms, no iframes, no links to anything but the document's own https addresses. Escape &, < and > in the text.
        |
        |The document:
        |```
        |$markdown
        |```
        """.trimMargin()

    /** The theme and the slides of the AI's [answer]; no slides when it held none. */
    fun parse(answer: String): Content {
        val text = answer.trim()
            .removePrefix("```html").removePrefix("```")
            .removeSuffix("```")
            .trim()
        val style = STYLE.findAll(text).joinToString("\n") { it.groupValues[1].trim() }
        val slides = SECTION.findAll(text)
            .map { sanitize(it.groupValues[1]).trim() }
            .filter { it.isNotEmpty() }
            .toList()
        return Content(style = sanitizeStyle(style), slides = slides)
    }

    /** The whole page: the frame with [content]'s theme and slides, titled [title]. */
    fun page(title: String, content: Content): String = buildString {
        append(HEAD_START)
        append("<title>").append(escape(title)).append("</title>\n")
        append("<style>\n").append(BASE_STYLE).append("</style>\n")
        if (content.style.isNotBlank()) {
            // After the base, so the theme of the AI wins.
            append("<style>\n").append(content.style).append("\n</style>\n")
        }
        append("</head>\n<body>\n<main id=\"stage\">\n")
        content.slides.forEach { slide ->
            append("<section class=\"slide\">\n").append(slide).append("\n</section>\n")
        }
        append("</main>\n")
        append(BODY_END)
    }

    /**
     * Takes out what could run or send data. The page lives in a sandbox of its own origin
     * anyway (the `Content-Security-Policy: sandbox` of the bucket); this keeps a document's text
     * from turning into behaviour the deck never had.
     */
    internal fun sanitize(html: String): String =
        html.replace(DANGEROUS_ELEMENT, "")
            .replace(DANGEROUS_TAG, "")
            .replace(EVENT_ATTRIBUTE, "")
            .replace(JAVASCRIPT_URL, "\"#\"")

    /** A style can't close its element and open a script. */
    private fun sanitizeStyle(css: String): String = css.replace(Regex("</?\\s*(style|script)[^>]*>", RegexOption.IGNORE_CASE), "")

    private fun escape(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private val OPTIONS = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)

    private val STYLE = Regex("<style[^>]*>(.*?)</style>", OPTIONS)

    private val SECTION = Regex("<section\\b[^>]*\\bclass\\s*=\\s*[\"'][^\"']*\\bslide\\b[^\"']*[\"'][^>]*>(.*?)</section>", OPTIONS)

    private val DANGEROUS_ELEMENT =
        Regex("<(script|iframe|object|embed|form|style|template|noscript)\\b.*?</\\1\\s*>", OPTIONS)

    private val DANGEROUS_TAG =
        Regex("</?(script|iframe|object|embed|form|style|template|noscript|base|meta|link|frame|frameset)\\b[^>]*>", OPTIONS)

    private val EVENT_ATTRIBUTE = Regex("\\s+on[a-z]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)", OPTIONS)

    private val JAVASCRIPT_URL = Regex("[\"']\\s*javascript:[^\"']*[\"']", OPTIONS)

    private const val HEAD_START = """<!doctype html>
<html>
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
"""

    private const val BASE_STYLE = """  :root { --bg: #0f1117; --fg: #f3f4f6; --muted: #9ca3af; --accent: #7c9cff; }
  * { box-sizing: border-box; margin: 0; }
  html, body { height: 100%; background: var(--bg); color: var(--fg); overflow: hidden;
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; }
  #stage { position: absolute; left: 50%; top: 50%; width: 1280px; height: 720px;
    transform-origin: center; }
  .slide { position: absolute; inset: 0; padding: 72px 96px; display: none; flex-direction: column;
    justify-content: center; gap: 28px; }
  .slide.active { display: flex; animation: in .35s ease; }
  @keyframes in { from { opacity: 0; transform: translateY(12px); } to { opacity: 1; transform: none; } }
  h1 { font-size: 72px; line-height: 1.05; letter-spacing: -0.02em; }
  h2 { font-size: 52px; line-height: 1.1; color: var(--accent); }
  p, li { font-size: 30px; line-height: 1.4; color: var(--fg); }
  ul, ol { padding-left: 1.2em; display: grid; gap: 14px; }
  img { max-width: 100%; max-height: 460px; object-fit: contain; align-self: center; }
  table { border-collapse: collapse; font-size: 26px; }
  th, td { padding: 10px 16px; border-bottom: 1px solid var(--muted); text-align: left; }
  blockquote { font-size: 40px; line-height: 1.3; border-left: 6px solid var(--accent); padding-left: 32px; }
  .muted { color: var(--muted); }
  #bar { position: fixed; left: 0; bottom: 0; height: 4px; background: var(--accent); transition: width .3s; }
  #count { position: fixed; right: 16px; bottom: 12px; font-size: 14px; color: var(--muted); }
  @media print {
    html, body { overflow: visible; height: auto; }
    #stage { position: static; transform: none !important; width: auto; height: auto; }
    .slide { display: flex !important; position: relative; width: 1280px; height: 720px; page-break-after: always; }
    #bar, #count { display: none; }
  }
"""

    private val BODY_END = """<div id="bar"></div>
<div id="count" aria-live="polite"></div>
<script>
  const slides = [...document.querySelectorAll('.slide')];
  const stage = document.getElementById('stage');
  let current = Math.min(Math.max(parseInt(location.hash.slice(1), 10) - 1 || 0, 0), slides.length - 1);

  function fit() {
    const scale = Math.min(innerWidth / 1280, innerHeight / 720);
    stage.style.transform = `translate(-50%, -50%) scale(${'$'}{scale})`;
  }

  function show(index) {
    current = Math.min(Math.max(index, 0), slides.length - 1);
    slides.forEach((slide, i) => slide.classList.toggle('active', i === current));
    document.getElementById('bar').style.width = `${'$'}{((current + 1) / slides.length) * 100}%`;
    document.getElementById('count').textContent = `${'$'}{current + 1} / ${'$'}{slides.length}`;
    history.replaceState(null, '', `#${'$'}{current + 1}`);
  }

  addEventListener('resize', fit);
  addEventListener('keydown', (event) => {
    if (['ArrowRight', 'ArrowDown', 'PageDown', ' ', 'Enter'].includes(event.key)) { event.preventDefault(); show(current + 1); }
    if (['ArrowLeft', 'ArrowUp', 'PageUp', 'Backspace'].includes(event.key)) { event.preventDefault(); show(current - 1); }
    if (event.key === 'Home') show(0);
    if (event.key === 'End') show(slides.length - 1);
    if (event.key === 'f') document.fullscreenElement ? document.exitFullscreen() : document.documentElement.requestFullscreen?.();
  });
  addEventListener('click', (event) => {
    if (event.target.closest('a, button')) return;
    show(event.clientX > innerWidth / 3 ? current + 1 : current - 1);
  });
  let touchX = null;
  addEventListener('touchstart', (event) => { touchX = event.touches[0].clientX; }, { passive: true });
  addEventListener('touchend', (event) => {
    if (touchX === null) return;
    const dx = event.changedTouches[0].clientX - touchX;
    if (Math.abs(dx) > 40) show(dx < 0 ? current + 1 : current - 1);
    touchX = null;
  });

  fit();
  show(current);
</script>
</body>
</html>
"""
}

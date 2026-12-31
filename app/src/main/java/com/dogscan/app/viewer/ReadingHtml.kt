package com.dogscan.app.viewer

private const val STYLE = """
<meta name="viewport" content="width=device-width, initial-scale=1">
<style>
html,body{background:#fff !important}
body{margin:0 !important;padding:22px !important;max-width:none !important;width:auto !important;color:#14181f;
font-size:17px !important;line-height:1.6 !important;overflow-wrap:break-word}
p,li,td,th,div,span,font,a,b,i,u{font-size:inherit !important;line-height:inherit !important}
p,div,h1,h2,h3,h4{margin-left:0 !important;margin-right:0 !important;text-indent:0 !important;width:auto !important}
h1{font-size:23px !important;line-height:1.25 !important}
h2,h3,h4{font-size:19px !important;line-height:1.3 !important}
td,th{font-size:15px !important;height:auto !important}
img{max-width:100% !important;height:auto !important}
table{display:block !important;overflow-x:auto;width:auto !important;max-width:100% !important}
td,th,col{width:auto !important}
td,th{min-width:64px}
</style>
"""

/**
 * Reading view at night. The document names its own colors, so all of them are turned around, with their hue kept, and
 * pictures are turned back.
 */
private const val NIGHT = """
<style>
html{filter:invert(.9) hue-rotate(180deg)}
img{filter:invert(1) hue-rotate(180deg)}
</style>
"""

/** Puts the reading style last in the head, so it wins over the styles of the exported document. */
fun readingHtml(html: String) = html.withStyle(STYLE)

/** [html] is what [readingHtml] made. */
fun nightReadingHtml(html: String) = html.withStyle(NIGHT)

private fun String.withStyle(style: String): String {
    val end = indexOf("</head>", ignoreCase = true)
    return if (end < 0) style + this else substring(0, end) + style + substring(end)
}

package com.dogscan.app.tools

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.dogscan.app.R

enum class ToolGroup(@param:StringRes val title: Int) {
    SCAN(R.string.tools_scan), IMPORT(R.string.tools_import), CONVERT(R.string.tools_convert),
    EDIT(R.string.tools_edit), UTILITIES(R.string.tools_utilities),
}

/** What a tool starts from. [NOTHING] means that it asks by itself, or that it opens another part of the app. */
enum class Needs { NOTHING, DOCUMENT, DOCUMENTS }

enum class Tool(
    @param:StringRes val title: Int, @param:DrawableRes val icon: Int, val group: ToolGroup, val needs: Needs = Needs.DOCUMENT,
) {
    ID_CARDS(R.string.tool_id_cards, R.drawable.ic_id_card, ToolGroup.SCAN, Needs.NOTHING),
    BOOK(R.string.tool_book, R.drawable.ic_book, ToolGroup.SCAN, Needs.NOTHING),
    SLIDES(R.string.tool_slides, R.drawable.ic_slides, ToolGroup.SCAN, Needs.NOTHING),
    WHITEBOARD(R.string.tool_whiteboard, R.drawable.ic_whiteboard, ToolGroup.SCAN, Needs.NOTHING),
    EXTRACT_TEXT(R.string.tool_extract_text, R.drawable.ic_text, ToolGroup.SCAN),
    ID_PHOTO(R.string.tool_id_photo, R.drawable.ic_id_photo, ToolGroup.SCAN, Needs.NOTHING),
    TIMESTAMP(R.string.tool_timestamp, R.drawable.ic_clock, ToolGroup.SCAN, Needs.NOTHING),

    IMPORT_IMAGES(R.string.tool_import_images, R.drawable.ic_image, ToolGroup.IMPORT, Needs.NOTHING),
    IMPORT_FILES(R.string.tool_import_files, R.drawable.ic_import_file, ToolGroup.IMPORT, Needs.NOTHING),

    TO_PDF(R.string.tool_to_pdf, R.drawable.ic_to_pdf, ToolGroup.CONVERT, Needs.DOCUMENTS),
    TO_WORD(R.string.tool_to_word, R.drawable.ic_to_word, ToolGroup.CONVERT),
    TO_POWERPOINT(R.string.tool_to_powerpoint, R.drawable.ic_to_slides, ToolGroup.CONVERT),
    TO_IMAGES(R.string.tool_to_images, R.drawable.ic_images, ToolGroup.CONVERT),
    LONG_IMAGE(R.string.tool_long_image, R.drawable.ic_long_image, ToolGroup.CONVERT),

    SIGN(R.string.tool_sign, R.drawable.ic_sign, ToolGroup.EDIT),
    WATERMARK(R.string.tool_watermark, R.drawable.ic_stamp, ToolGroup.EDIT),
    MERGE(R.string.tool_merge, R.drawable.ic_merge, ToolGroup.EDIT, Needs.DOCUMENTS),
    EXTRACT_PAGES(R.string.tool_extract_pages, R.drawable.ic_extract, ToolGroup.EDIT),
    REORDER(R.string.tool_reorder, R.drawable.ic_reorder, ToolGroup.EDIT),
    LOCK(R.string.tool_lock, R.drawable.ic_lock, ToolGroup.EDIT),
    COMPRESS(R.string.tool_compress, R.drawable.ic_compress, ToolGroup.EDIT),

    PRINT(R.string.tool_print, R.drawable.ic_print, ToolGroup.UTILITIES),
    SCAN_CODE(R.string.tool_scan_code, R.drawable.ic_qr, ToolGroup.UTILITIES, Needs.NOTHING),
}

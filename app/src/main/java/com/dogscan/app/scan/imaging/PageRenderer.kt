package com.dogscan.app.scan.imaging

import com.dogscan.app.scan.session.Page
import com.dogscan.app.scan.session.Shot
import com.dogscan.scan.FoundPage
import com.dogscan.scan.Quad
import java.io.File

const val PREVIEW_SIDE = 1400

/** Renders pages from their originals. Results are cached in the scan's folder, named after their settings. */
class PageRenderer(private val imaging: Imaging, private val folder: File) {
    private val cache = File(folder, "cache")

    /** The shot with its corners found. The whole photo stands in when no page is seen. */
    fun locate(shot: Shot): Shot {
        if (shot.corners != null) return shot
        val photo = File(folder, shot.photo)
        val found = imaging.findPage(photo)
        if (found != null && found.confidence >= FoundPage.SURE) return shot.with(found.quad)
        val (width, height) = sizeOf(photo)
        return shot.with(Quad.whole(width, height), flatten = false)
    }

    fun photo(shot: Shot) = File(folder, shot.photo)

    /** The page cut out and flattened, before any lighting. For an ID card this is the whole sheet. */
    fun plain(page: Page, maxSide: Int = PREVIEW_SIDE): File = if (page.isIdCard) {
        val cuts = page.shots.map { cut(page, it) }
        cached("sheet", cuts.map { it.name } to maxSide) { IdCardSheet.compose(cuts, it, maxSide) }
    } else {
        cut(page, page.shots.first())
    }

    /** The finished page. */
    fun render(page: Page, maxSide: Int = PREVIEW_SIDE): File {
        val finish = Finish(page.look, page.strength, page.keepInk)
        val done = page.shots.map { shot ->
            val cut = cut(page, shot)
            cached("page", listOf(cut.name, finish, maxSide)) { imaging.finish(cut, finish, it, maxSide) }
        }
        if (!page.isIdCard) return done.first()
        return cached("card", done.map { it.name } to maxSide) { IdCardSheet.compose(done, it, maxSide) }
    }

    private fun cut(page: Page, shot: Shot): File {
        val located = locate(shot)
        val cut = Cut(checkNotNull(located.quad), located.flatten, page.rotation, page.half)
        return cached("cut", shot.photo to cut) { imaging.cut(photo(shot), cut, it) }
    }

    private inline fun cached(kind: String, key: Any, make: (File) -> Unit): File {
        val file = File(cache.apply { mkdirs() }, "${kind}_${Integer.toHexString(key.toString().hashCode())}.jpg")
        if (file.length() == 0L) {
            // Made aside, so a picture cut short by a crash is never taken for a finished one.
            val temp = File(cache, "tmp_${file.name}")
            make(temp)
            check(temp.renameTo(file)) { "Cannot save ${file.name}" }
        }
        return file
    }
}

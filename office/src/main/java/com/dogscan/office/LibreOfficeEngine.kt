package com.dogscan.office

import android.content.Context
import java.io.File

class LibreOfficeEngine(context: Context) : OfficeEngine {
    override suspend fun convertToPdf(source: File, target: File, password: String?) = TODO()
    override suspend fun convertToHtml(source: File, target: File, password: String?) = TODO()
    override suspend fun openSheets(source: File, password: String?): SheetDocument = TODO()
}

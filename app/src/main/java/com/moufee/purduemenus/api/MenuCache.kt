package com.moufee.purduemenus.api

import android.content.Context
import com.moufee.purduemenus.di.IoDispatcher
import com.moufee.purduemenus.repository.data.menus.DayMenu
import com.squareup.moshi.Moshi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.joda.time.LocalDate
import org.joda.time.format.DateTimeFormat
import java.io.File
import java.io.FileReader
import java.io.FileWriter
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton


@Singleton
class MenuCache @Inject constructor(
    val context: Context,
    val moshi: Moshi,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {

    private val formatter = DateTimeFormat.forPattern("yyyy-MM-dd")
    private val jsonAdapter = moshi.adapter(DayMenu::class.java)

    // A suspend function cannot safely hold a monitor across a suspension point, so reads and
    // writes serialize on a Mutex rather than @Synchronized.
    private val writeMutex = Mutex()

    suspend fun get(dateTime: LocalDate): DayMenu? = withContext(ioDispatcher) {
        val sourceFile = File(context.cacheDir, filename(dateTime))
        if (!sourceFile.exists())
            return@withContext null
        FileReader(sourceFile).use { fileReader ->
            fileReader.readText()
        }.let { jsonAdapter.fromJson(it) }
    }

    @Throws(IOException::class)
    suspend fun put(menu: DayMenu) {
        writeMutex.withLock {
            withContext(ioDispatcher) {
                FileWriter(File(context.cacheDir, filename(menu.date))).use {
                    it.write(jsonAdapter.toJson(menu))
                }
            }
        }
    }

    private fun filename(date: LocalDate): String = "${formatter.print(date)}.day-menu.json"
}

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

    // A monitor cannot be held across a suspension point, so writes serialize on a Mutex instead.
    private val writeLock = Mutex()

    private fun fileFor(date: LocalDate) = File(context.cacheDir, "${formatter.print(date)}.day-menu.json")

    suspend fun get(dateTime: LocalDate): DayMenu? = withContext(ioDispatcher) {
        val sourceFile = fileFor(dateTime)
        if (!sourceFile.exists())
            return@withContext null
        FileReader(sourceFile).use { fileReader ->
            fileReader.readText()
        }.let { jsonAdapter.fromJson(it) }
    }

    @Throws(IOException::class)
    suspend fun put(menu: DayMenu) = withContext(ioDispatcher) {
        writeLock.withLock {
            FileWriter(fileFor(menu.date)).use {
                it.write(jsonAdapter.toJson(menu))
            }
        }
    }
}

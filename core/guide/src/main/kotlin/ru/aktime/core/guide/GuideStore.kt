package ru.aktime.core.guide

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.room.Room
import androidx.room.withTransaction
import androidx.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.util.concurrent.TimeUnit

class OriginalProvider : FileProvider()

object GuideStore {
    @Volatile private var instance: LocalGuide? = null
    fun open(context: Context): GuideRepository = local(context.applicationContext)
    internal fun local(context: Context) = instance ?: synchronized(this) {
        instance ?: LocalGuide(context, Room.databaseBuilder(context,GuideDatabase::class.java,"guide.db")
            .build(),PublicSites).also {
            instance = it
            val request = PeriodicWorkRequestBuilder<GuideWorker>(24,TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(1,TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "guide.check",ExistingPeriodicWorkPolicy.KEEP,request)
        }
    }
}

internal class LocalGuide(
    private val context:Context, private val db:GuideDatabase, private val client:SourceClient
) : GuideRepository {
    private val d=db.dao()
    private val installing=Mutex()
    private val checking=Mutex()
    private val originalDir get()=File(context.filesDir,"guide-originals")
    private var ready=false

    internal suspend fun install()=withContext(Dispatchers.IO) {
        installing.withLock {
            if(!ready) {
                val data=context.assets.open("akt-guide.json").bufferedReader().use { it.readText() }
                db.install(Json.decodeFromString<Catalog>(data))
                ready=true
            }
        }
    }

    private fun copyFile(row:CopyRow?):File? {
        if(row==null || !row.filename.matches(Regex("[a-z0-9-]+[.][0-9a-f]{64}[.](docx|pdf)"))) return null
        return File(originalDir,row.filename).takeIf { it.isFile && it.length()>0 }
    }
    override val answers = flow {
        install()
        val contents=d.entries().map { rows -> rows.map { Json.decodeFromString<GuideAnswer>(it.payload) } }
        emitAll(combine(contents,d.marks(),d.checks(),d.copies()) { entries,marks,checks,copies ->
            val now=LocalDate.now(moscow)
            val byId=marks.associateBy { it.id }
            val byDoc=checks.associateBy { it.document }
            val files=copies.mapNotNull { copy -> copyFile(copy)?.let { copy.document to copy.filename } }.toMap()
            entries.map { a ->
                val mark=byId[a.id]
                val check=byDoc[a.documentId]?.takeIf { it.checksum==a.checksum }
                val name=files[a.documentId]
                a.copy(favorite=mark?.favorite==true,recent=mark?.recent ?: 0L,saved=mark?.saved==true,
                    savedOriginal=name!=null, archived=name!=null && !name.contains(a.checksum),
                    stale=check?.warning?.isNotEmpty()==true || a.needsReview(now),
                    warning=check?.warning.orEmpty(),verified=check?.verified.orEmpty())
            }
        })
    }.flowOn(Dispatchers.IO).distinctUntilChanged()

    override val rooms=flow {
        install()
        emitAll(d.rooms().map { rows -> rows.map { Json.decodeFromString<GuideRoom>(it.payload) } })
    }.flowOn(Dispatchers.IO)

    private suspend fun update(id:String,block:(Mark)->Mark) {
        install()
        db.withTransaction { d.putMark(block(d.mark(id) ?: Mark(id))) }
    }
    override suspend fun favorite(id:String) = update(id) { it.copy(favorite=!it.favorite) }
    override suspend fun save(id:String) = update(id) { it.copy(saved=!it.saved) }
    override suspend fun visit(id:String) = update(id) { it.copy(recent=System.currentTimeMillis()) }

    private fun uri(file:File)=FileProvider.getUriForFile(context,context.packageName+".originals",file)
    override suspend fun local(documentId:String):Uri?=withContext(Dispatchers.IO) {
        copyFile(d.copy(documentId))?.let(::uri)
    }

    private suspend fun fetch(id:String,save:Boolean):Uri?=withContext(Dispatchers.IO) {
        install()
        checking.withLock {
            val answer=Json.decodeFromString<GuideAnswer>(requireNotNull(d.payload(id)))
            require(answer.official && (!save || answer.type in setOf("pdf","docx")))
            val last=d.checked(id)?.takeIf { it.checksum==answer.checksum } ?: SourceCheck(id,answer.checksum)
            val now=System.currentTimeMillis()
            val content=try {
                client.verify(answer,if(save)null else last)
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                val warning=(e as? Unverified)?.reason ?: "Нет связи с АКТ. Показана сохранённая редакция."
                d.putCheck(last.copy(attempted=now,warning=warning))
                throw Unverified(warning)
            }
            val verified=last.copy(attempted=now,verified=LocalDate.now(moscow).toString(),warning="",
                etag=if(content.code==304)last.etag else content.etag,
                modified=if(content.code==304)last.modified else content.modified)
            if(!save) {
                d.putCheck(verified)
                return@withLock null
            }
            val dir=originalDir
            if(!dir.isDirectory && !dir.mkdirs()) throw IOException()
            val file=File(dir,"$id.${answer.checksum}.${answer.type}")
            val temp=File.createTempFile("akt",".part",dir)
            try {
                temp.writeBytes(content.bytes)
                Files.move(temp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
                db.withTransaction {
                    d.putCopy(CopyRow(id,file.name))
                    d.putCheck(verified)
                }
                uri(file)
            } finally { temp.delete() }
        }
    }
    override suspend fun refresh(documentId:String):Boolean=try {
        fetch(documentId,false)
        true
    } catch(e:IOException) { false }
    override suspend fun download(documentId:String):Uri=requireNotNull(fetch(documentId,true))

    suspend fun due():List<String> {
        install()
        val history=d.checks().first().associateBy { it.document }
        val now=System.currentTimeMillis()
        return answers.first().filter { a ->
            val last=history[a.documentId]
            a.official && (last==null || now-last.attempted > if(last.warning.isEmpty()) 14L*86400000 else 600000L)
        }.map { it.documentId }.distinct().sortedBy { history[it]?.attempted ?: 0L }.take(4)
    }
}

class GuideWorker(context:Context,params:WorkerParameters): CoroutineWorker(context,params) {
    override suspend fun doWork(): Result {
        val guide=GuideStore.local(applicationContext)
        var success=true
        for(id in guide.due()) {
            if(!guide.refresh(id)) success=false
            delay(750)
        }
        return if(success || runAttemptCount>=2) Result.success() else Result.retry()
    }
}

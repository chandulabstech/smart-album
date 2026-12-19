package com.chandulabs.smartalbum

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "photos", indices = [Index("takenAt"), Index("analyzed")])
data class Photo(
    @PrimaryKey val id: Long,              // MediaStore id (photos are indexed in place, never copied)
    val uri: String, val name: String, val takenAt: Long, val w: Int, val h: Int, val size: Long,
    val analyzed: Int = 0,                 // 0 = pending, 1 = done, 2 = failed
    val fav: Boolean = false, val archived: Boolean = false, val locked: Boolean = false,
    val trashedAt: Long? = null, val description: String? = null, val summary: String? = null,
    @ColumnInfo(defaultValue = "") val folder: String = "",
    @ColumnInfo(defaultValue = "0") val isVideo: Boolean = false, @ColumnInfo(defaultValue = "0") val duration: Long = 0,   // videos: length in ms   // device folder (MediaStore bucket): Camera, Screenshots, WhatsApp Images…
)
class PendingFolder(val name: String, val n: Int)
class FolderRow(val name: String, val n: Int, val coverUri: String)

/** The catalog table: one row per detail of a photo (key/value/score). */
@Entity(tableName = "catalog", indices = [Index("photoId"), Index("key"), Index("value")])
data class CatalogRow(@PrimaryKey(autoGenerate = true) val rid: Long = 0, val photoId: Long, val key: String, val value: String, val score: Float = 1f)

@Entity(tableName = "embeddings") class Embedding(@PrimaryKey val photoId: Long, val vec: ByteArray)
@Entity(tableName = "albums") data class Album(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val personId: Long? = null)  // personId != null => auto album of a named person
@Entity(tableName = "album_photos", primaryKeys = ["albumId", "photoId"], indices = [Index("photoId")]) data class AlbumPhoto(val albumId: Long, val photoId: Long, @ColumnInfo(defaultValue = "0") val manual: Boolean = false)  // manual = added by the user (auto sync never removes these)
@Entity(tableName = "faces", indices = [Index("photoId"), Index("personId")])
class Face(@PrimaryKey(autoGenerate = true) val id: Long = 0, val photoId: Long, val personId: Long?, val emb: ByteArray, val thumb: ByteArray, val size: Int, val l: Float, val t: Float, val r: Float, val b: Float)
@Entity(tableName = "people") data class Person(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val hidden: Boolean = false)
@Entity(tableName = "meta") data class Meta(@PrimaryKey val k: String, val v: String)

class FacePerson(val photoId: Long, val personId: Long)
data class PersonRow(val id: Long, val name: String, val hidden: Boolean, val n: Int, val coverFaceId: Long)
class FaceLite(val id: Long, val personId: Long?, val emb: ByteArray, val size: Int)
class FaceChip(val id: Long, val personId: Long?, val name: String?, val thumb: ByteArray)
data class KeyValueCount(val key: String, val value: String, val n: Int)
data class IdScore(val photoId: Long, val s: Float)

@Dao
interface PhotoDao {
    // photos
    @Query("SELECT * FROM photos WHERE trashedAt IS NULL AND archived = 0 AND locked = 0 ORDER BY takenAt DESC") fun timeline(): Flow<List<Photo>>
    @Query("SELECT folder AS name, COUNT(*) AS n, (SELECT uri FROM photos p2 WHERE p2.folder = photos.folder AND p2.trashedAt IS NULL AND p2.archived = 0 AND p2.locked = 0 ORDER BY p2.takenAt DESC LIMIT 1) AS coverUri FROM photos WHERE folder != '' AND trashedAt IS NULL AND archived = 0 AND locked = 0 GROUP BY folder ORDER BY n DESC") fun folders(): Flow<List<FolderRow>>
    @Query("SELECT * FROM photos WHERE isVideo = 1 AND trashedAt IS NULL AND archived = 0 AND locked = 0 ORDER BY takenAt DESC") fun videos(): Flow<List<Photo>>
    @Query("SELECT * FROM photos WHERE folder = :f AND trashedAt IS NULL AND archived = 0 AND locked = 0 ORDER BY takenAt DESC") fun inFolder(f: String): Flow<List<Photo>>
    @Query("UPDATE photos SET folder = :f WHERE id = :id") suspend fun setFolder(id: Long, f: String)
    @Query("SELECT id FROM photos WHERE folder = ''") suspend fun idsWithoutFolder(): List<Long>
    @Query("SELECT * FROM photos WHERE fav = 1 AND trashedAt IS NULL AND locked = 0 ORDER BY takenAt DESC") fun favorites(): Flow<List<Photo>>
    @Query("SELECT * FROM photos WHERE archived = 1 AND trashedAt IS NULL AND locked = 0 ORDER BY takenAt DESC") fun archive(): Flow<List<Photo>>
    @Query("SELECT * FROM photos WHERE trashedAt IS NOT NULL ORDER BY trashedAt DESC") fun trash(): Flow<List<Photo>>
    @Query("SELECT * FROM photos WHERE locked = 1 AND trashedAt IS NULL ORDER BY takenAt DESC") fun locked(): Flow<List<Photo>>
    @Query("SELECT * FROM photos WHERE id IN (:ids)") suspend fun byIds(ids: List<Long>): List<Photo>
    @Query("SELECT * FROM photos WHERE id = :id") suspend fun get(id: Long): Photo?
    @Query("SELECT id FROM photos") suspend fun allIds(): List<Long>
    @Query("SELECT * FROM photos WHERE analyzed = 0 ORDER BY takenAt DESC") suspend fun pending(): List<Photo>
    @Query("SELECT COUNT(*) FROM photos WHERE analyzed = 0") fun pendingCount(): Flow<Int>
    @Query("SELECT folder AS name, COUNT(*) AS n FROM photos WHERE analyzed = 0 AND trashedAt IS NULL GROUP BY folder") fun pendingByFolder(): Flow<List<PendingFolder>>
    @Query("SELECT COUNT(*) FROM photos") fun total(): Flow<Int>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertPhotos(p: List<Photo>)
    @Query("DELETE FROM photos WHERE id IN (:ids)") suspend fun deletePhotos(ids: List<Long>)
    @Query("UPDATE photos SET fav = :v WHERE id IN (:ids)") suspend fun setFav(ids: List<Long>, v: Boolean)
    @Query("UPDATE photos SET archived = :v WHERE id IN (:ids)") suspend fun setArchived(ids: List<Long>, v: Boolean)
    @Query("UPDATE photos SET locked = :v WHERE id IN (:ids)") suspend fun setLocked(ids: List<Long>, v: Boolean)
    @Query("UPDATE photos SET trashedAt = :t WHERE id IN (:ids)") suspend fun setTrashed(ids: List<Long>, t: Long?)
    @Query("UPDATE photos SET analyzed = :a, summary = :s WHERE id = :id") suspend fun markAnalyzed(id: Long, a: Int, s: String?)
    @Query("UPDATE photos SET description = :d WHERE id = :id") suspend fun setDescription(id: Long, d: String?)
    @Query("UPDATE photos SET takenAt = :t WHERE id = :id") suspend fun setTakenAt(id: Long, t: Long)

    // catalog
    @Insert suspend fun insertRows(r: List<CatalogRow>)
    @Query("DELETE FROM catalog WHERE photoId = :id") suspend fun clearRows(id: Long)
    @Query("DELETE FROM catalog WHERE photoId = :id AND `key` = :k") suspend fun clearKey(id: Long, k: String)
    @Query("SELECT * FROM catalog WHERE photoId = :id ORDER BY rid") suspend fun rows(id: Long): List<CatalogRow>
    @Query("SELECT photoId, MAX(score) AS s FROM catalog WHERE (value = :w OR value LIKE :w || ' %' OR value LIKE '% ' || :w OR value LIKE '% ' || :w || ' %' OR value LIKE '%, ' || :w || '%') GROUP BY photoId") suspend fun matchWord(w: String): List<IdScore>
    @Query("SELECT photoId, MAX(score) AS s FROM catalog WHERE value LIKE '%' || :w || '%' GROUP BY photoId") suspend fun containsWord(w: String): List<IdScore>
    @Query("SELECT DISTINCT photoId FROM catalog WHERE `key` = :k AND value = :v") suspend fun idsWith(k: String, v: String): List<Long>
    @Query("SELECT DISTINCT photoId FROM catalog WHERE `key` IN (:ks)") suspend fun idsWithKeys(ks: List<String>): List<Long>
    @Query("SELECT `key`, value, COUNT(DISTINCT photoId) AS n FROM catalog WHERE `key` IN (:ks) GROUP BY `key`, value ORDER BY n DESC") suspend fun counts(ks: List<String>): List<KeyValueCount>
    @Query("SELECT photoId, CAST(value AS REAL) AS s FROM catalog WHERE `key` = :k") suspend fun numeric(k: String): List<IdScore>
    @Query("SELECT COUNT(*) FROM catalog") fun catalogSize(): Flow<Int>
    @Query("SELECT value FROM catalog WHERE `key` IN (:ks) GROUP BY value ORDER BY COUNT(*) DESC LIMIT 40") suspend fun topValues(ks: List<String>): List<String>

    // embeddings
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putEmbedding(e: Embedding)
    @Query("SELECT * FROM embeddings") suspend fun embeddings(): List<Embedding>

    // albums
    @Insert suspend fun addAlbum(a: Album): Long
    @Query("SELECT * FROM albums ORDER BY personId IS NULL, name") fun albums(): Flow<List<Album>>
    @Query("SELECT * FROM albums") suspend fun albumsList(): List<Album>
    @Query("SELECT * FROM album_photos") suspend fun allAlbumPhotos(): List<AlbumPhoto>
    @Query("SELECT * FROM catalog WHERE `key` IN (:ks)") suspend fun rowsOfKeys(ks: List<String>): List<CatalogRow>
    @Query("SELECT DISTINCT photoId, personId FROM faces WHERE personId IS NOT NULL") suspend fun facePersons(): List<FacePerson>
    @Query("SELECT COUNT(*) FROM album_photos") fun albumLinks(): Flow<Int>
    @Query("UPDATE albums SET name = :n WHERE id = :id") suspend fun renameAlbum(id: Long, n: String)
    @Query("DELETE FROM albums WHERE id = :id") suspend fun deleteAlbum(id: Long)
    @Query("DELETE FROM album_photos WHERE albumId = :id") suspend fun clearAlbum(id: Long)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun addToAlbum(l: List<AlbumPhoto>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addAuto(l: List<AlbumPhoto>)
    @Query("DELETE FROM album_photos WHERE albumId = :a AND manual = 0 AND photoId IN (:ids)") suspend fun removeAuto(a: Long, ids: List<Long>)
    @Query("DELETE FROM album_photos WHERE albumId = :a AND photoId IN (:ids)") suspend fun removeFromAlbum(a: Long, ids: List<Long>)
    @Query("SELECT p.* FROM photos p JOIN album_photos ap ON ap.photoId = p.id WHERE ap.albumId = :a AND p.trashedAt IS NULL AND p.locked = 0 ORDER BY p.takenAt DESC") fun albumPhotos(a: Long): Flow<List<Photo>>
    @Query("SELECT photoId FROM album_photos WHERE albumId = :a") suspend fun albumIds(a: Long): List<Long>
    @Query("SELECT albumId, COUNT(*) AS n FROM album_photos GROUP BY albumId") suspend fun albumCounts(): List<AlbumCount>

    // faces & people
    @Insert suspend fun insertFaces(f: List<Face>)
    @Query("DELETE FROM faces WHERE photoId = :id") suspend fun clearFaces(id: Long)
    @Query("SELECT id, personId, emb, size FROM faces") suspend fun allFaces(): List<FaceLite>
    @Query("UPDATE faces SET personId = :p WHERE id = :id") suspend fun assignFace(id: Long, p: Long?)
    @Insert suspend fun addPerson(p: Person): Long
    @Query("SELECT p.id AS id, p.name AS name, p.hidden AS hidden, COUNT(DISTINCT f.photoId) AS n, (SELECT id FROM faces WHERE personId = p.id ORDER BY size DESC LIMIT 1) AS coverFaceId FROM people p JOIN faces f ON f.personId = p.id GROUP BY p.id ORDER BY (p.name = '') ASC, n DESC")
    fun people(): Flow<List<PersonRow>>
    @Query("SELECT thumb FROM faces WHERE id = :id") suspend fun faceThumb(id: Long): ByteArray?
    @Query("SELECT f.id AS id, f.personId AS personId, p.name AS name, f.thumb AS thumb FROM faces f LEFT JOIN people p ON p.id = f.personId WHERE f.photoId = :photoId ORDER BY f.size DESC")
    suspend fun faceChips(photoId: Long): List<FaceChip>
    @Query("SELECT DISTINCT photoId FROM faces WHERE personId = :p") suspend fun photoIdsOfPerson(p: Long): List<Long>
    @Query("SELECT DISTINCT photoId FROM faces WHERE personId IN (:ps)") suspend fun photoIdsOfPeople(ps: List<Long>): List<Long>
    @Query("SELECT * FROM people") suspend fun peopleList(): List<Person>
    @Query("UPDATE people SET name = :n WHERE id = :id") suspend fun renamePerson(id: Long, n: String)
    @Query("UPDATE people SET hidden = :h WHERE id = :id") suspend fun hidePerson(id: Long, h: Boolean)
    @Query("UPDATE faces SET personId = :to WHERE personId = :from") suspend fun moveFaces(from: Long, to: Long)
    @Query("DELETE FROM people WHERE id = :id") suspend fun deletePerson(id: Long)
    @Query("DELETE FROM people WHERE id NOT IN (SELECT DISTINCT personId FROM faces WHERE personId IS NOT NULL)") suspend fun deleteEmptyPeople()
    @Query("SELECT COUNT(*) FROM faces") fun faceCount(): Flow<Int>
    @Query("SELECT * FROM meta WHERE k = :k") suspend fun meta(k: String): Meta?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putMeta(m: Meta)
}
data class AlbumCount(val albumId: Long, val n: Int)

@Database(entities = [Photo::class, CatalogRow::class, Embedding::class, Album::class, AlbumPhoto::class, Meta::class, Face::class, Person::class], version = 6, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    // 2 -> 3: albums can be auto-created for named people (keeps all existing data)
    abstract fun dao(): PhotoDao
    companion object { val M23 = object : androidx.room.migration.Migration(2, 3) { override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) { db.execSQL("ALTER TABLE albums ADD COLUMN personId INTEGER") } }
        val M34 = object : androidx.room.migration.Migration(3, 4) { override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) { db.execSQL("ALTER TABLE album_photos ADD COLUMN manual INTEGER NOT NULL DEFAULT 0") } }
        val M45 = object : androidx.room.migration.Migration(4, 5) { override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) { db.execSQL("ALTER TABLE photos ADD COLUMN folder TEXT NOT NULL DEFAULT ''") } }
        val M56 = object : androidx.room.migration.Migration(5, 6) { override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) { db.execSQL("ALTER TABLE photos ADD COLUMN isVideo INTEGER NOT NULL DEFAULT 0"); db.execSQL("ALTER TABLE photos ADD COLUMN duration INTEGER NOT NULL DEFAULT 0") } }
        @Volatile private var i: AppDb? = null
        fun get(c: Context): AppDb = i ?: synchronized(this) { i ?: Room.databaseBuilder(c.applicationContext, AppDb::class.java, "photos.db").addMigrations(M23, M34, M45, M56).fallbackToDestructiveMigration().build().also { i = it } } }
}

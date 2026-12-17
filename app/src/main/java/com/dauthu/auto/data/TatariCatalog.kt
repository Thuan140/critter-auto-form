package com.dauthu.auto.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.dauthu.auto.model.Element
import com.dauthu.auto.model.Role
import com.dauthu.auto.model.TatariFamily
import com.dauthu.auto.model.TatariForm
import com.google.gson.JsonParser
import java.util.concurrent.ConcurrentHashMap

class TatariCatalog(context: Context) {
    private val appContext = context.applicationContext
    private val familiesById = LinkedHashMap<String, TatariFamily>()
    private val formToFamilyId = HashMap<String, String>()

    @Volatile
    private var loaded = false

    companion object {
        @Volatile
        private var sharedInstance: TatariCatalog? = null

        private val sharedSpriteCache = ConcurrentHashMap<String, Bitmap>()

        fun getInstance(context: Context): TatariCatalog {
            return sharedInstance ?: synchronized(this) {
                sharedInstance ?: TatariCatalog(context.applicationContext).also { sharedInstance = it }
            }
        }
    }

    fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val jsonText = appContext.assets.open("tatari_catalog.json").bufferedReader().use { it.readText() }
            val root = JsonParser.parseString(jsonText).asJsonObject
            val familiesArr = root.getAsJsonArray("families")
            for (elem in familiesArr) {
                val obj = elem.asJsonObject
                val fid = obj.get("family_id").asString
                val name = obj.get("name").asString
                val element = Element.fromApi(obj.get("element")?.asString) ?: continue
                val role = Role.fromApi(obj.get("role")?.asString) ?: continue
                val formsArr = obj.getAsJsonArray("forms")
                val forms = formsArr.map { fe ->
                    val fo = fe.asJsonObject
                    TatariForm(
                        formId = fo.get("form_id").asString,
                        name = fo.get("name").asString,
                        tier = fo.get("tier").asInt
                    )
                }.sortedBy { it.tier }
                familiesById[fid] = TatariFamily(fid, name, element, role, forms)
                for (f in forms) {
                    formToFamilyId[f.formId.lowercase()] = fid
                }
            }
            val mapObj = root.getAsJsonObject("form_to_family")
            if (mapObj != null) {
                for ((k, v) in mapObj.entrySet()) {
                    formToFamilyId[k.lowercase()] = v.asString
                }
            }
            loaded = true
        }
    }

    fun allFamilies(): List<TatariFamily> {
        ensureLoaded()
        return familiesById.values.toList()
    }

    fun familyById(familyId: String): TatariFamily? {
        ensureLoaded()
        return familiesById[familyId]
    }

    fun familyForForm(formId: String): TatariFamily? {
        ensureLoaded()
        val fid = formToFamilyId[formId.lowercase()] ?: formId.lowercase()
        return familiesById[fid]
    }

    fun familiesInBucket(element: Element, role: Role): List<TatariFamily> {
        ensureLoaded()
        return familiesById.values.filter { it.element == element && it.role == role }
    }

    fun loadSpriteBitmap(formId: String): Bitmap? {
        sharedSpriteCache[formId]?.takeIf { !it.isRecycled }?.let { return it }
        return try {
            appContext.assets.open("sprites/$formId.png").use { stream ->
                BitmapFactory.decodeStream(stream)?.also { bmp ->
                    sharedSpriteCache[formId] = bmp
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}

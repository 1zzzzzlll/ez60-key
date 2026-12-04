package net.neet.zoom.core.auth

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.model.EnrollField
import net.neet.zoom.core.model.MemberDayItem
import net.neet.zoom.core.model.MemberDayProbe
import net.neet.zoom.core.model.MemberDayWatch
import net.neet.zoom.core.model.Session
import net.neet.zoom.core.network.client.CommunityClient
import net.neet.zoom.core.network.json.IovJson
import net.neet.zoom.core.network.json.asObj
import net.neet.zoom.core.network.json.bool
import net.neet.zoom.core.network.json.dataList
import net.neet.zoom.core.network.json.int
import net.neet.zoom.core.network.json.str
import net.neet.zoom.core.network.json.unwrapData
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 会员日列表 / 海报 / 报名。
 *
 * 列表和海报走公开 `activitySearch` + `activitiesBackDetail`。
 * 已报名状态和表单要登录后再打 `v2/activityDetail` / `fieldDisplay`。
 */
@Singleton
class MemberDayRepository @Inject constructor(
    private val community: CommunityClient,
    private val sessionStore: SessionStore,
    private val store: MemberDayStore,
) {
    val watch = store.state

    /** 记下当前最新一期，并判断有没有新的能报名的。 */
    suspend fun probe(): Outcome<MemberDayProbe> {
        val items = when (val r = list()) {
            is Outcome.Ok -> r.value
            is Outcome.Err -> return r
        }
        val seed = items.maxByOrNull { it.period ?: -1 }
        if (seed == null || seed.period == null) {
            return Outcome.Ok(MemberDayProbe(store.state.value))
        }
        val live = when (val d = detail(seed.id)) {
            is Outcome.Ok -> d.value
            is Outcome.Err -> seed
        }
        val alert = store.wouldAlert(live)
        val offer = store.wouldOffer(live)
        store.record(live)
        if (alert) store.markAlerted(live)
        Diag.i("member-day", "latest ${live.period} enter=${live.canEnter} alert=$alert offer=$offer")
        return Outcome.Ok(MemberDayProbe(store.state.value, alert, offer))
    }

    fun dismissOffer(watch: MemberDayWatch) = store.markOffered(watch)

    suspend fun list(): Outcome<List<MemberDayItem>> {
        val r = community.get(
            "/api-content/appActivity/activitySearch",
            mapOf("name" to "会员日", "pageNo" to "1", "pageSize" to "50"),
        )
        val seeds = when (r) {
            is Outcome.Ok -> parseSearch(r.value)
            is Outcome.Err -> return r
        }
        // 搜索结果自己的 id 就是点进去的 id。补标题时只填空字段，绝不换 id。
        val recovered = coroutineScope {
            seeds.filter { it.title.isBlank() }.map { seed ->
                async { hydrate(seed) }
            }.awaitAll()
        }
        val rows = (seeds.filter { it.title.isNotBlank() } + recovered)
            .filter { MemberDayItem.isMemberDayTitle(it.title) }
            .distinctBy { it.id }
            .sortedByDescending { it.period ?: 0 }
        return Outcome.Ok(rows)
    }

    suspend fun detail(id: String): Outcome<MemberDayItem> {
        val pub = when (val r = backDetail(id)) {
            is Outcome.Ok -> r.value
            is Outcome.Err -> return r
        }
        val live = when (val r = community.postJson("/api-content/appActivity/v2/activityDetail/$id", "{}")) {
            is Outcome.Ok -> parseDetail(unwrapData(r.value), pub).copy(id = id)
            is Outcome.Err -> pub
        }
        return Outcome.Ok(live)
    }

    suspend fun fields(id: String): Outcome<List<EnrollField>> {
        val fromDetail = when (
            val r = community.postJson("/api-content/appActivity/v2/activityDetail/$id", "{}")
        ) {
            is Outcome.Ok -> parseFields(unwrapData(r.value)["registerFields"])
            is Outcome.Err -> emptyList()
        }
        if (fromDetail.isNotEmpty()) return Outcome.Ok(autofill(fromDetail))
        return when (val r = community.postJson("/api-content/appActivity/fieldDisplay/$id", "{}")) {
            is Outcome.Ok -> Outcome.Ok(autofill(parseFields(r.value["data"])))
            is Outcome.Err -> Outcome.Ok(emptyList())
        }
    }

    suspend fun enroll(id: String, fields: List<EnrollField>): Outcome<Unit> {
        val nestedMust = fields.firstOrNull { it.nested && it.must }
        if (nestedMust != null) {
            return Outcome.Err("「${nestedMust.fieldName}」需要到跃马星空填写")
        }
        val missing = fields.firstOrNull { it.must && !it.nested && it.value.isBlank() }
        if (missing != null) return Outcome.Err("请填写${missing.fieldName}")
        val body = buildJsonArray {
            fields.filter { !it.nested }.forEach { field ->
                add(
                    buildJsonObject {
                        put("fieldName", field.fieldName)
                        put("id", field.id)
                        put("jsonName", field.jsonName)
                        put("jsonFlag", 0)
                        put("fieldValue", field.value)
                    },
                )
            }
        }.toString()
        return when (val r = community.postJson("/api-content/appActivity/v2/activitiesEnter/$id", body)) {
            is Outcome.Ok -> Outcome.Ok(Unit)
            is Outcome.Err -> {
                val msg = r.message
                if (ALREADY.any { it in msg }) Outcome.Ok(Unit) else r
            }
        }
    }

    private suspend fun hydrate(seed: MemberDayItem): MemberDayItem {
        if (seed.id.isBlank()) return seed
        return when (val d = backDetail(seed.id)) {
            is Outcome.Ok -> seed.copy(
                title = d.value.title.ifBlank { seed.title },
                bannerUrl = d.value.bannerUrl.ifBlank { seed.bannerUrl },
                posterUrl = d.value.posterUrl.ifBlank { seed.posterUrl },
                startTime = d.value.startTime.ifBlank { seed.startTime },
                endTime = d.value.endTime.ifBlank { seed.endTime },
                registerStatus = d.value.registerStatus.ifBlank { seed.registerStatus },
                registerNum = d.value.registerNum.takeIf { it > 0 } ?: seed.registerNum,
            )
            is Outcome.Err -> seed
        }
    }

    private suspend fun backDetail(id: String): Outcome<MemberDayItem> {
        return when (val r = community.postJson("/api-content/appActivity/activitiesBackDetail/$id", "{}")) {
            is Outcome.Ok -> {
                val parsed = parseDetail(unwrapData(r.value), MemberDayItem(id = id, title = ""))
                if (parsed.id.isNotBlank() && parsed.id != id) {
                    Outcome.Err("活动对不上")
                } else {
                    Outcome.Ok(parsed.copy(id = id))
                }
            }
            is Outcome.Err -> r
        }
    }

    private fun parseSearch(root: JsonObject): List<MemberDayItem> =
        root.dataList().mapNotNull { o ->
            val id = o.str("id", "activityId")
            if (id.isBlank()) return@mapNotNull null
            val title = o.str("name", "title")
            val banner = https(o.str("bannerUrl"))
            MemberDayItem(
                id = id,
                title = title,
                bannerUrl = banner,
                posterUrl = banner,
                startTime = o.str("activityStartTime"),
                endTime = o.str("activityEndTime"),
                registerStatus = o.str("registerStatus"),
            )
        }

    private fun parseDetail(o: JsonObject, base: MemberDayItem? = null): MemberDayItem {
        val title = o.str("title", "name").ifBlank { base?.title.orEmpty() }
        val banner = https(o.str("bannerUrl")).ifBlank { base?.bannerUrl.orEmpty() }
        val poster = posterOf(o.str("content")).ifBlank { banner }.ifBlank { base?.posterUrl.orEmpty() }
        val buttons = intList(o["buttons"])
        val entered = o.bool("enter") || buttons.any { it == 5 || it == 6 } ||
            o.str("registerStatus").contains("已报名")
        val canEnter = buttons.contains(4) || o.str("registerStatus").contains("报名中")
        return MemberDayItem(
            id = o.str("id", "activityId").ifBlank { base?.id.orEmpty() },
            title = title,
            bannerUrl = banner,
            posterUrl = poster,
            startTime = o.str("activityStartTime").ifBlank { base?.startTime.orEmpty() },
            endTime = o.str("activityEndTime").ifBlank { base?.endTime.orEmpty() },
            registerStatus = o.str("registerStatus").ifBlank { base?.registerStatus.orEmpty() },
            registerNum = o.int("registerNum").takeIf { it > 0 } ?: base?.registerNum ?: 0,
            entered = entered || (base?.entered == true),
            canEnter = canEnter || (base?.canEnter == true && !entered),
        )
    }

    private fun parseFields(raw: kotlinx.serialization.json.JsonElement?): List<EnrollField> {
        val list = when (raw) {
            is JsonArray -> raw.mapNotNull { it.asObj() }
            is JsonObject -> listOf(raw)
            is JsonPrimitive -> {
                val text = raw.contentOrNull.orEmpty()
                if (text.startsWith("[")) {
                    (IovJson.parseToJsonElement(text) as? JsonArray)?.mapNotNull { it.asObj() }.orEmpty()
                } else {
                    emptyList()
                }
            }
            else -> emptyList()
        }
        return list.map { o ->
            EnrollField(
                id = o.str("id"),
                fieldName = o.str("fieldName"),
                jsonName = o.str("jsonName"),
                value = o.str("jsonValue", "fieldValue", "selectValue"),
                must = o.bool("isMust") || o.bool("must"),
                sourceType = o.int("sourceType"),
                nested = o.int("sourceType") == 2,
            )
        }
    }

    private fun autofill(fields: List<EnrollField>): List<EnrollField> {
        val session = sessionStore.current() ?: return fields
        return fields.map { field ->
            if (field.value.isNotBlank() || field.nested) field
            else field.copy(value = guess(field, session))
        }
    }

    private fun guess(field: EnrollField, session: Session): String {
        val key = (field.jsonName + field.fieldName).lowercase()
        return when {
            "vin" in key -> session.vin
            "phone" in key || "mobile" in key || "手机" in field.fieldName -> session.mobile
            "plate" in key || "车牌" in field.fieldName -> session.plate
            "name" in key || "姓名" in field.fieldName || "昵称" in field.fieldName ->
                session.nickname.ifBlank { session.accountName }
            else -> ""
        }
    }

    private fun intList(raw: kotlinx.serialization.json.JsonElement?): List<Int> {
        val arr = raw as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            (el as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
        }
    }

    private fun posterOf(content: String): String {
        IMG.find(content)?.groupValues?.get(1)?.let { return https(it) }
        val trimmed = content.trim()
        if (trimmed.startsWith("http")) return https(trimmed)
        return ""
    }

    private fun https(raw: String): String {
        val u = raw.trim()
        return if (u.startsWith("http://", true)) "https://${u.removePrefix("http://")}" else u
    }

    private companion object {
        val IMG = Regex("""src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val ALREADY = listOf("已报名", "已经报名", "重复报名")
    }
}

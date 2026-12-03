package com.labkitexpress.app

import android.content.Context
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class EquipmentItem(
    val id: String,
    val name: String,
    val slug: String,
    val category: String,
    val shortDescription: String,
    val description: String,
    val fee: Double,
    val deposit: Double,
    val total: Int,
    val available: Int,
    val specifications: String,
    val accessories: String,
    val handling: String,
    val image: String
)

data class RentalItem(
    val id: String,
    val number: String,
    val status: String,
    val startDate: String,
    val endDate: String,
    val purpose: String,
    val note: String,
    val student: String,
    val studentCode: String,
    val equipment: String
)

class SupabaseClient(context: Context) {
    companion object {
        const val BASE_URL = "https://vhndnxpyaqnuoljdosan.supabase.co"
        const val PUBLIC_KEY = "sb_publishable_0ddUZKTNUaLjVc3Q_97TmA_9TFxYCAf"
        const val AUTH_REDIRECT = "labkitexpress://auth-callback"
    }

    private val prefs = context.getSharedPreferences("labkit_session", Context.MODE_PRIVATE)
    val isSignedIn: Boolean get() = prefs.getString("access", null) != null
    val userId: String get() = prefs.getString("user_id", "") ?: ""
    val fullName: String get() = prefs.getString("full_name", "") ?: ""
    val email: String get() = prefs.getString("email", "") ?: ""
    val role: String get() = prefs.getString("role", "student") ?: "student"

    private fun http(url: String, method: String, body: JSONObject? = null, token: String? = null): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("apikey", PUBLIC_KEY)
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer ${token ?: PUBLIC_KEY}")
            if (method == "POST" || method == "PATCH" || method == "PUT") doOutput = true
        }
        if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val result = stream?.use { input -> BufferedReader(InputStreamReader(input)).readText() }.orEmpty()
        connection.disconnect()
        if (code !in 200..299) {
            val message = try {
                val error = JSONObject(result)
                error.optString("msg").ifBlank { error.optString("message") }
                    .ifBlank { error.optString("error_description") }
                    .ifBlank { error.optString("error") }
            } catch (_: Exception) { "" }
            throw IllegalStateException(message.ifBlank { "Request failed (HTTP $code). Please try again." })
        }
        return result
    }

    private fun refreshIfNeeded() {
        val refresh = prefs.getString("refresh", null) ?: return
        val expiry = prefs.getLong("expires", 0L)
        if (expiry > System.currentTimeMillis() / 1000 + 60) return
        try {
            val body = JSONObject().put("refresh_token", refresh)
            val data = JSONObject(http("$BASE_URL/auth/v1/token?grant_type=refresh_token", "POST", body))
            saveSession(data)
        } catch (_: Exception) { signOut() }
    }

    private fun api(path: String, method: String = "GET", body: JSONObject? = null): String {
        refreshIfNeeded()
        return http("$BASE_URL/rest/v1/$path", method, body, prefs.getString("access", null))
    }

    private fun auth(path: String, method: String, body: JSONObject): JSONObject =
        JSONObject(http("$BASE_URL/auth/v1/$path", method, body))

    private fun saveSession(data: JSONObject) {
        val user = data.optJSONObject("user") ?: JSONObject()
        val current = prefs.edit()
            .putString("access", data.optString("access_token").takeIf { it.isNotBlank() })
            .putString("refresh", data.optString("refresh_token").takeIf { it.isNotBlank() })
            .putLong("expires", System.currentTimeMillis() / 1000 + data.optLong("expires_in", 3600))
            .putString("user_id", user.optString("id"))
            .putString("email", user.optString("email"))
        current.apply()
        if (user.optString("id").isNotBlank()) loadProfile()
    }

    fun signIn(email: String, password: String) {
        saveSession(auth("token?grant_type=password", "POST", JSONObject().put("email", email).put("password", password)))
    }

    fun signUp(name: String, studentId: String, department: String, email: String, password: String): Boolean {
        val metadata = JSONObject().put("full_name", name).put("student_id", studentId).put("department", department)
        val redirect = Uri.encode(AUTH_REDIRECT)
        val data = auth("signup?redirect_to=$redirect", "POST", JSONObject().put("email", email).put("password", password).put("data", metadata))
        if (data.has("access_token")) saveSession(data)
        return data.has("access_token")
    }

    fun sendPasswordReset(email: String) {
        val redirect = Uri.encode(AUTH_REDIRECT)
        http("$BASE_URL/auth/v1/recover?redirect_to=$redirect", "POST", JSONObject().put("email", email))
    }

    fun resendSignupConfirmation(email: String) {
        val redirect = Uri.encode(AUTH_REDIRECT)
        http("$BASE_URL/auth/v1/resend?redirect_to=$redirect", "POST", JSONObject().put("type", "signup").put("email", email))
    }

    fun setRecoverySession(access: String, refresh: String?) {
        val claims = try {
            val payload = access.split('.').getOrNull(1) ?: ""
            JSONObject(String(Base64.decode(payload, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING), Charsets.UTF_8))
        } catch (_: Exception) { JSONObject() }
        prefs.edit().putString("access", access).putString("refresh", refresh)
            .putLong("expires", claims.optLong("exp", System.currentTimeMillis() / 1000 + 3600))
            .putString("user_id", claims.optString("sub"))
            .putString("email", claims.optString("email"))
            .apply()
    }

    fun updatePassword(password: String) {
        refreshIfNeeded()
        http("$BASE_URL/auth/v1/user", "PUT", JSONObject().put("password", password), prefs.getString("access", null))
    }

    fun loadProfile() {
        val rows = JSONArray(api("profiles?id=eq.${Uri.encode(userId)}&select=full_name,email,role"))
        if (rows.length() > 0) {
            val profile = rows.getJSONObject(0)
            prefs.edit().putString("full_name", profile.optString("full_name"))
                .putString("email", profile.optString("email", email))
                .putString("role", profile.optString("role", "student")).apply()
        }
    }

    fun signOut() { prefs.edit().clear().apply() }

    fun equipment(): List<EquipmentItem> {
        val rows = JSONArray(api("equipment?select=id,name,slug,short_description,description,specifications,image_paths,included_accessories,handling_instructions,rental_fee,deposit_amount,total_quantity,unavailable_quantity,category:categories(name)&is_active=eq.true&order=name.asc"))
        return (0 until rows.length()).map { i -> rows.getJSONObject(i).toEquipment() }
    }

    private fun JSONObject.toEquipment(): EquipmentItem {
        val imagePaths = optJSONArray("image_paths") ?: JSONArray()
        val category = optJSONObject("category")?.optString("name").orEmpty()
        val specs = optJSONObject("specifications") ?: JSONObject()
        val specNames = specs.names()
        val specText = (0 until specs.length()).joinToString("\n") { index ->
            val key = specNames?.optString(index).orEmpty()
            "$key: ${specs.opt(key)}"
        }
        val accessories = optJSONArray("included_accessories") ?: JSONArray()
        return EquipmentItem(
            id = optString("id"), name = optString("name"), slug = optString("slug"), category = category,
            shortDescription = optString("short_description"), description = optString("description"),
            fee = optDouble("rental_fee"), deposit = optDouble("deposit_amount"), total = optInt("total_quantity"),
            available = (optInt("total_quantity") - optInt("unavailable_quantity")).coerceAtLeast(0),
            specifications = specText,
            accessories = (0 until accessories.length()).joinToString(", ") { accessories.optString(it) },
            handling = optString("handling_instructions"), image = imagePaths.optString(0)
        )
    }

    fun myRentals(): List<RentalItem> = parseRentals(JSONArray(api("rental_requests?select=*,rental_request_items(quantity,equipment(name))&order=created_at.desc")), false)

    fun adminRentals(): List<RentalItem> = parseRentals(JSONArray(api("rental_requests?select=*,profiles(full_name,student_id),rental_request_items(quantity,equipment(name))&order=created_at.desc")), true)

    private fun parseRentals(rows: JSONArray, admin: Boolean): List<RentalItem> = (0 until rows.length()).map { i ->
        val row = rows.getJSONObject(i)
        val lines = row.optJSONArray("rental_request_items") ?: JSONArray()
        val items = (0 until lines.length()).joinToString(", ") { n ->
            val line = lines.getJSONObject(n)
            "${line.optInt("quantity")}× ${line.optJSONObject("equipment")?.optString("name") ?: "Equipment"}"
        }
        val profile = row.optJSONObject("profiles") ?: JSONObject()
        RentalItem(row.optString("id"), row.optString("request_number"), row.optString("status"),
            row.optString("start_date"), row.optString("end_date"), row.optString("purpose"),
            row.optString("student_note"), if (admin) profile.optString("full_name", "Student") else "",
            if (admin) profile.optString("student_id") else "", items)
    }

    fun createRequest(itemId: String, quantity: Int, start: String, end: String, purpose: String, note: String) {
        api("rpc/create_rental_request", "POST", JSONObject().put("p_equipment_id", itemId).put("p_quantity", quantity)
            .put("p_start", start).put("p_end", end).put("p_purpose", purpose).put("p_note", note))
    }

    fun cancelRequest(id: String) { api("rpc/cancel_rental_request", "POST", JSONObject().put("p_request_id", id)) }
    fun reviewRequest(id: String, approve: Boolean, note: String = "") {
        api("rpc/${if (approve) "approve" else "reject"}_rental_request", "POST", JSONObject().put("p_request_id", id).put("p_admin_note", note))
    }
    fun issueRental(id: String, dueAt: String, condition: String) {
        api("rpc/issue_rental", "POST", JSONObject().put("p_request_id", id).put("p_due_at", dueAt)
            .put("p_condition", condition).put("p_accessories", JSONArray()).put("p_note", ""))
    }
    fun returnRental(id: String, condition: String, note: String, unavailable: Int) {
        api("rpc/return_rental", "POST", JSONObject().put("p_request_id", id).put("p_condition", condition)
            .put("p_returned_accessories", JSONArray()).put("p_notes", note).put("p_unavailable_units", unavailable))
    }
    fun addEquipment(name: String, fee: Double, quantity: Int) {
        val slug = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        val body = JSONObject().put("name", name).put("slug", slug).put("short_description", "New equipment listing")
            .put("description", "Add a description for this equipment.").put("specifications", JSONObject())
            .put("image_paths", JSONArray()).put("included_accessories", JSONArray()).put("handling_instructions", "")
            .put("rental_fee", fee).put("deposit_amount", 0).put("total_quantity", quantity).put("is_active", true)
        api("equipment", "POST", body)
    }
}


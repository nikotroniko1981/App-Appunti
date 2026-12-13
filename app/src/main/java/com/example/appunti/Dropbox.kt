package com.example.appunti

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Dropbox {
    private const val REDIRECT = "appunti://dropbox"
    private const val TOKEN_URL = "https://api.dropboxapi.com/oauth2/token"
    private const val B64 = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP

    private fun prefs(c: Context) = c.getSharedPreferences("dropbox", Context.MODE_PRIVATE)
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun appKey(c: Context): String = prefs(c).getString("appkey", "") ?: ""
    fun setAppKey(c: Context, k: String) { prefs(c).edit().putString("appkey", k.trim()).apply() }
    fun connected(c: Context) = !prefs(c).getString("refresh", "").isNullOrEmpty()

    fun startLogin(c: Context) {
        val bytes = ByteArray(48)
        SecureRandom().nextBytes(bytes)
        val verifier = Base64.encodeToString(bytes, B64)
        prefs(c).edit().putString("verifier", verifier).apply()
        val challenge = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()), B64)
        val url = "https://www.dropbox.com/oauth2/authorize?client_id=${enc(appKey(c))}&response_type=code" +
            "&code_challenge=$challenge&code_challenge_method=S256&token_access_type=offline&redirect_uri=${enc(REDIRECT)}"
        c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun finishLogin(c: Context, code: String): Boolean = try {
        val v = prefs(c).getString("verifier", "") ?: ""
        val r = post(TOKEN_URL, "code=${enc(code)}&grant_type=authorization_code&code_verifier=${enc(v)}" +
            "&client_id=${enc(appKey(c))}&redirect_uri=${enc(REDIRECT)}")
        prefs(c).edit().putString("refresh", r.getString("refresh_token")).apply()
        true
    } catch (e: Exception) { false }

    private fun accessToken(c: Context): String {
        val rt = prefs(c).getString("refresh", "") ?: ""
        return post(TOKEN_URL, "grant_type=refresh_token&refresh_token=${enc(rt)}&client_id=${enc(appKey(c))}")
            .getString("access_token")
    }

    private fun post(url: String, body: String): JSONObject {
        val con = URL(url).openConnection() as HttpURLConnection
        con.requestMethod = "POST"
        con.doOutput = true
        con.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        con.outputStream.use { it.write(body.toByteArray()) }
        val ok = con.responseCode in 200..299
        val s = (if (ok) con.inputStream else con.errorStream)?.bufferedReader()?.readText() ?: ""
        if (!ok) throw Exception(s)
        return JSONObject(s)
    }

    private fun upload(token: String, name: String, data: ByteArray): String {
        val con = URL("https://content.dropboxapi.com/2/files/upload").openConnection() as HttpURLConnection
        con.requestMethod = "POST"
        con.doOutput = true
        con.setRequestProperty("Authorization", "Bearer $token")
        con.setRequestProperty("Dropbox-API-Arg", JSONObject().put("path", "/$name").put("mode", "overwrite").toString())
        con.setRequestProperty("Content-Type", "application/octet-stream")
        con.outputStream.use { it.write(data) }
        val ok = con.responseCode in 200..299
        val s = (if (ok) con.inputStream else con.errorStream)?.bufferedReader()?.readText() ?: ""
        if (!ok) throw Exception(s)
        return JSONObject(s).optString("path_display")
    }

    private fun dname(id: String): String {
        val d = id.toLongOrNull() ?: 0L
        return "Appunto " + SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.ITALY).format(Date(d))
    }

    private fun push(c: Context, t: String, id: String): String {
        val n = dname(id)
        val last = upload(t, "$n.png", Store.png(c, id).readBytes())
        val x = Store.txt(c, id)
        if (x.exists() && x.length() > 0) upload(t, "$n.txt", x.readBytes())
        val a = Store.audio(c, id)
        if (a.exists()) upload(t, "$n.m4a", a.readBytes())
        return last
    }

    fun lastResult(c: Context): String = prefs(c).getString("last", "") ?: ""
    private fun setLast(c: Context, s: String) { prefs(c).edit().putString("last", s).apply() }

    fun syncNote(c: Context, id: String) {
        if (!connected(c)) return
        Thread {
            try { setLast(c, "Ultimo invio riuscito: " + push(c, accessToken(c), id)) }
            catch (e: Exception) { setLast(c, "Ultimo errore: ${e.message}") }
        }.start()
    }

    fun syncAll(c: Context, done: (String) -> Unit) {
        if (!connected(c)) { done("Prima collega Dropbox"); return }
        Thread {
            try {
                val t = accessToken(c)
                var last = ""
                var n = 0
                Store.list(c).forEach { last = push(c, t, it.nameWithoutExtension); n++ }
                done("Fatto: $n appunti inviati. Ultimo file su Dropbox: $last")
            } catch (e: Exception) { done("Errore: ${e.message}") }
        }.start()
    }
}

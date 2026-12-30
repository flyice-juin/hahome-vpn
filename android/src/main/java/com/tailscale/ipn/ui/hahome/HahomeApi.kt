// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause
// Hahome VPN client additions.

package com.tailscale.ipn.ui.hahome

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** A hahome API failure. [unauthorized] means the access token was rejected. */
class HahomeApiException(message: String, val unauthorized: Boolean = false) : Exception(message)

/**
 * Thin client for the hahome account and VPN endpoints used by the Windows client (jwt_server).
 * Calls are blocking; the repository runs them on IO.
 */
class HahomeApi {
  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
  }

  fun login(email: String, password: String): HahomeSession {
    val payload = buildJsonObject {
      put("email", email)
      put("password", password)
    }
    val data =
        request("POST", "/user/login", payload, token = null, timeoutMs = 30_000) as? JsonObject
            ?: throw HahomeApiException("登录响应格式异常")
    val tokens = data["tokens"] as? JsonObject
    fun pick(name: String): String? =
        (data[name] as? JsonPrimitive)?.contentOrNull
            ?: (tokens?.get(name) as? JsonPrimitive)?.contentOrNull
    val access = pick("access_token")
    val refresh = pick("refresh_token")
    if (access.isNullOrBlank() || refresh.isNullOrBlank()) {
      throw HahomeApiException("登录响应缺少 token")
    }
    val user = data["user"] as? JsonObject
    return HahomeSession(
        email =
            (user?.get("email") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: email,
        accessToken = access,
        refreshToken = refresh,
        userName =
            (user?.get("name") as? JsonPrimitive)?.contentOrNull
                ?: (user?.get("nickname") as? JsonPrimitive)?.contentOrNull,
    )
  }

  fun refreshAccessToken(refreshToken: String): String {
    val payload = buildJsonObject { put("refresh_token", refreshToken) }
    val data =
        request("POST", "/frp/refresh-token", payload, token = null, timeoutMs = 15_000)
            as? JsonObject ?: throw HahomeApiException("刷新 token 响应格式异常")
    val access = (data["access_token"] as? JsonPrimitive)?.contentOrNull
    if (access.isNullOrBlank()) throw HahomeApiException("刷新响应缺少 access_token")
    return access
  }

  fun vpnStatus(token: String): HahomeVpnOverview {
    val data =
        request("GET", "/vpn/status", null, token) as? JsonObject
            ?: throw HahomeApiException("VPN 状态响应格式异常")
    val vpn = data["vpn"] as? JsonObject ?: JsonObject(emptyMap())
    return parseVpn(vpn)
  }

  fun vpnEnable(token: String) {
    request("POST", "/vpn/enable", buildJsonObject { put("hostname", "") }, token)
  }

  fun vpnDeviceKey(token: String): HahomeDeviceKey {
    val data =
        request("POST", "/vpn/device-key", null, token) as? JsonObject
            ?: throw HahomeApiException("接入密钥响应格式异常")
    val key = (data["device_key"] as? JsonPrimitive)?.contentOrNull.orEmpty()
    if (!key.startsWith("hskey-auth-") && !key.startsWith("tskey-auth-")) {
      throw HahomeApiException("服务端未返回有效的接入密钥（设备数可能已达上限）")
    }
    return HahomeDeviceKey(
        deviceKey = key,
        expiresAt = (data["expires_at"] as? JsonPrimitive)?.contentOrNull,
        deviceCount =
            (data["device_count"] as? JsonPrimitive)?.let {
              it.intOrNull ?: it.contentOrNull?.toIntOrNull()
            },
        maxDevices =
            (data["max_devices"] as? JsonPrimitive)?.let {
              it.intOrNull ?: it.contentOrNull?.toIntOrNull()
            },
    )
  }

  fun vpnRemoveDevice(token: String, nodeId: String) {
    requireNodeId(nodeId)
    request("DELETE", "/vpn/device/$nodeId", null, token)
  }

  fun vpnSetDeviceDisplayName(token: String, nodeId: String, displayName: String) {
    requireNodeId(nodeId)
    request(
        "POST",
        "/vpn/device/$nodeId/display-name",
        buildJsonObject { put("display_name", displayName) },
        token,
    )
  }

  fun vpnRenameDevice(token: String, nodeId: String, name: String) {
    requireNodeId(nodeId)
    request("POST", "/vpn/device/$nodeId/rename", buildJsonObject { put("name", name) }, token)
  }

  private fun requireNodeId(nodeId: String) {
    if (nodeId.isBlank() || nodeId.any { !it.isDigit() }) {
      throw HahomeApiException("设备 ID 无效")
    }
  }

  internal fun parseVpn(vpn: JsonObject): HahomeVpnOverview {
    val baseDomain =
        (vpn["base_domain"] as? JsonPrimitive)?.contentOrNull?.trim()?.trim('.')?.takeIf {
          it.isNotEmpty()
        } ?: HahomeConfig.BASE_DOMAIN

    val devices =
        (vpn["devices"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }
            ?.map { d ->
              val name = d.string("name").orEmpty()
              val hostname = d.string("hostname").orEmpty()
              val dnsName = dnsName(d.string("dns_name").orEmpty(), name, hostname, baseDomain)
              val looksLikeHa =
                  name.startsWith("ha-") ||
                      hostname.startsWith("ha-") ||
                      dnsName.substringBefore('.').startsWith("ha-")
              HahomeVpnDevice(
                  id = d.string("id").orEmpty(),
                  name = name,
                  hostname = hostname,
                  dnsName = dnsName,
                  displayName = d.string("display_name").orEmpty(),
                  ip =
                      d.string("ip").orEmpty().ifBlank {
                        d.string("tailscale_ip").orEmpty().ifBlank { d.string("ipv4").orEmpty() }
                      },
                  online = d.boolean("online") ?: false,
                  isHa = looksLikeHa,
              )
            }
            .orEmpty()

    val capabilities =
        (vpn["capabilities"] as? JsonObject)?.let { caps ->
          HahomeVpnCapabilities(
              deviceRename = caps.boolean("device_rename") ?: false,
              deviceDisplayName = caps.boolean("device_display_name") ?: false,
          )
        } ?: HahomeVpnCapabilities()

    return HahomeVpnOverview(
        enabled = vpn.boolean("enabled") ?: false,
        baseDomain = baseDomain,
        maxDevices =
            (vpn["max_devices"] as? JsonPrimitive)?.let {
              it.intOrNull ?: it.contentOrNull?.toIntOrNull()
            } ?: 5,
        devices = devices,
        capabilities = capabilities,
    )
  }

  private fun dnsName(raw: String, name: String, hostname: String, baseDomain: String): String {
    val candidate = raw.ifBlank { name.ifBlank { hostname } }
    return fqdn(candidate, baseDomain)
  }

  private fun fqdn(label: String, baseDomain: String): String {
    val cleaned = label.trim().trimEnd('.')
    if (cleaned.isEmpty()) return ""
    if (cleaned.contains('.')) return cleaned
    return if (baseDomain.isBlank()) cleaned else "$cleaned.$baseDomain"
  }

  private fun request(
      method: String,
      path: String,
      payload: JsonObject?,
      token: String?,
      timeoutMs: Int = 20_000,
  ): JsonElement? {
    val conn =
        (URL(HahomeConfig.API_BASE + path).openConnection() as HttpURLConnection).apply {
          requestMethod = method
          connectTimeout = timeoutMs
          readTimeout = timeoutMs
          instanceFollowRedirects = true
          setRequestProperty("Accept", "application/json")
          setRequestProperty("User-Agent", HahomeConfig.USER_AGENT)
          setRequestProperty("Accept-Language", "zh-CN")
          if (!token.isNullOrEmpty()) {
            setRequestProperty("Authorization", "Bearer $token")
          }
          if (payload != null) {
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
          }
        }
    try {
      if (payload != null) {
        conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
      }
      val code = conn.responseCode
      val stream = if (code in 200..299) conn.inputStream else conn.errorStream
      val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
      val body =
          if (text.isBlank()) null else runCatching { json.parseToJsonElement(text) }.getOrNull()

      if (code == 401) {
        throw HahomeApiException(errorMessage(body, code), unauthorized = true)
      }
      if (code !in 200..299) {
        throw HahomeApiException(errorMessage(body, code))
      }
      if (body is JsonObject) {
        val success = (body["success"] as? JsonPrimitive)?.booleanOrNull
        if (success == false) {
          throw HahomeApiException(errorMessage(body, code))
        }
      }
      return body
    } catch (e: HahomeApiException) {
      throw e
    } catch (e: IOException) {
      throw HahomeApiException("无法连接 hahome 服务，请检查网络（${e.message ?: "网络错误"}）")
    } catch (e: Exception) {
      throw HahomeApiException("请求 hahome 服务失败（${e.message ?: "未知错误"}）")
    } finally {
      conn.disconnect()
    }
  }

  private fun errorMessage(body: JsonElement?, code: Int): String {
    val obj = body as? JsonObject
    val message =
        (obj?.get("message") as? JsonPrimitive)?.contentOrNull
            ?: (obj?.get("detail") as? JsonPrimitive)?.contentOrNull
    return message?.takeIf { it.isNotBlank() }
        ?: if (code == 401) "access_token 已过期" else "服务错误 (HTTP $code)"
  }

  private fun JsonObject.string(name: String): String? =
      (this[name] as? JsonPrimitive)?.contentOrNull

  private fun JsonObject.boolean(name: String): Boolean? =
      (this[name] as? JsonPrimitive)?.booleanOrNull
}

package com.ipvio.stream

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/** Typed, first-party-only requests. No synthetic Xtream passwords or bearer
 * query parameters. These helpers are staged until the catalogue and all
 * Media3 data sources (including downloads and redirects) use account scope. */
internal object BlofyPaidRoutes {
    private val root="https://blofyplayer.com/".toHttpUrl()
    private val format=Regex("v1\\.[0-9a-f-]{36}\\.[A-Za-z0-9_-]{43}")
    enum class Action(val wire:String) {
        LIVE_CATEGORIES("get_live_categories"),MOVIE_CATEGORIES("get_vod_categories"),
        SERIES_CATEGORIES("get_series_categories"),LIVE("get_live_streams"),
        MOVIES("get_vod_streams"),SERIES("get_series"),
        MOVIE_INFO("get_vod_info"),SERIES_INFO("get_series_info"),
        SHORT_EPG("get_short_epg")
    }
    private fun id(value:String):String {
        require(value.matches(Regex("[0-9]{1,20}")))
        return value
    }
    private fun authorize(url:HttpUrl,bearer:String):Request {
        require(format.matches(bearer))
        require(url.scheme=="https"&&url.host==root.host&&url.port==443&&url.username.isEmpty()&&url.password.isEmpty())
        return Request.Builder().url(url).get().header("Authorization","Bearer "+bearer)
            .header("Cache-Control","no-store").header("Accept","application/json").build()
    }
    fun catalog(action:Action,bearer:String,identifier:String?=null,category:String?=null):Request {
        val u=root.newBuilder().addPathSegment("player_api.php").addQueryParameter("action",action.wire)
        when(action) {
            Action.MOVIE_INFO -> u.addQueryParameter("vod_id",id(requireNotNull(identifier)))
            Action.SERIES_INFO -> u.addQueryParameter("series_id",id(requireNotNull(identifier)))
            Action.SHORT_EPG -> u.addQueryParameter("stream_id",id(requireNotNull(identifier)))
            else -> require(identifier==null)
        }
        if(category!=null){
            require(action in setOf(Action.LIVE,Action.MOVIES,Action.SERIES))
            u.addQueryParameter("category_id",id(category))
        }
        return authorize(u.build(),bearer)
    }
    enum class Media(val wire:String){ LIVE("live"),MOVIE("movie"),SERIES("series") }
    fun media(kind:Media,identifier:String,extension:String):HttpUrl {
        // The TS/MP4-style protected route is documented. Do not guess HLS
        // segment authorization or allow arbitrary upstream extensions.
        val ext=extension.lowercase(java.util.Locale.ROOT)
        require(ext in setOf("ts","mp4","mkv","avi","mov","webm","m4v","mpg","mpeg"))
        val safe=id(identifier)
        return root.newBuilder().addPathSegments("api/v1/stream/media")
            .addPathSegment(kind.wire).addPathSegment("$safe.$ext").build()
    }
    /** No authorization on artwork, third-party URLs, other ports, or other API paths. */
    fun isProtectedMedia(url:HttpUrl):Boolean =
        url.scheme=="https"&&url.host==root.host&&url.port==443&&url.username.isEmpty()&&url.password.isEmpty()&&
            url.query==null&&url.fragment==null&&
            Regex("/api/v1/stream/media/(live|movie|series)/[0-9]{1,20}\\.(ts|mp4|mkv|avi|mov|webm|m4v|mpg|mpeg)").matches(url.encodedPath)
}

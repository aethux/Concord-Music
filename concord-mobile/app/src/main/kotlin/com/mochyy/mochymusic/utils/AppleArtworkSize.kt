package com.mochyy.mochymusic.utils

import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.size.pxOrElse
import com.mochyy.mochymusic.applesync.AppleCovers

/**
 * Concord: asks Apple for the artwork at the size the surface is drawing, instead of the 300 px URL
 * the library stored. Apple's image paths carry the requested size, so the same stored URL answers a
 * sharp player background and a small list thumbnail without rewriting every row.
 */
object AppleArtworkSize : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val data = request.data
        if (data !is String) return chain.proceed()
        val width = chain.size.width.pxOrElse { 0 }
        val height = chain.size.height.pxOrElse { 0 }
        val sized = AppleCovers.sizedForDraw(data, width, height) ?: return chain.proceed()
        if (sized == data) return chain.proceed()
        return chain.withRequest(request.newBuilder().data(sized).build()).proceed()
    }
}

// Loads the sharpest picture that makes sense for where it is shown.

package com.trapnewz.rusttube

import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.intercept.Interceptor
import coil3.network.HttpException
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.size.Dimension
import java.util.Collections

/** Lists name small pictures, and there often is a sharp one. The core knows where. */
object Sharp : Interceptor {
    /** YouTube has no picture there, so nobody asks a second time. */
    private val missing: MutableSet<String> = Collections.synchronizedSet(HashSet())

    fun open() = SingletonImageLoader.setSafe { context: Context -> ImageLoader.Builder(context).components { add(Sharp) }.build() }

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val address = chain.request.data as? String ?: return chain.proceed()
        // The longer side counts: Shorts are tall.
        val pixels = maxOf((chain.size.width as? Dimension.Pixels)?.px ?: 0, (chain.size.height as? Dimension.Pixels)?.px ?: 0)
        val wish = fields("address" to address, "pixels" to pixels).toString().encodeToByteArray()
        for (one in Core.value<List<String>>("pictures", wish).orEmpty()) {
            if (one == address || one in missing) continue
            val result = chain.withRequest(chain.request.newBuilder().data(one).build()).proceed()
            if (result !is ErrorResult) return result
            if ((result.throwable as? HttpException)?.response?.code == 404) missing += one
        }
        return chain.proceed()
    }
}

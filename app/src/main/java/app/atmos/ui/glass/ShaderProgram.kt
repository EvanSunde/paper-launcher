package app.atmos.ui.glass

import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.ShaderBrush

/**
 * One UI-thread program and brush. Android invalidates the native shader even when a setter
 * repeats the previous value. Keep the last successful values on the program itself, since
 * different icons and panes can draw with it in any order. Always rebind mutable inputs.
 */
@RequiresApi(33)
internal class ShaderProgram(source: String) {
    private val shader = RuntimeShader(source)
    val brush = ShaderBrush(shader)
    private val values = HashMap<String, FloatArray>()

    fun setInputShader(name: String, input: Shader) = shader.setInputShader(name, input)
    fun setInputBuffer(name: String, input: BitmapShader) = shader.setInputBuffer(name, input)

    fun setFloatUniform(name: String, x: Float) = update(name, 1, x)
    fun setFloatUniform(name: String, x: Float, y: Float) = update(name, 2, x, y)
    fun setFloatUniform(name: String, x: Float, y: Float, z: Float) = update(name, 3, x, y, z)
    fun setFloatUniform(name: String, x: Float, y: Float, z: Float, w: Float) = update(name, 4, x, y, z, w)

    private fun update(name: String, count: Int, x: Float, y: Float = 0f, z: Float = 0f, w: Float = 0f): Boolean {
        val previous = values[name]
        if (previous != null && previous.size == count &&
            previous[0].toRawBits() == x.toRawBits() &&
            (count < 2 || previous[1].toRawBits() == y.toRawBits()) &&
            (count < 3 || previous[2].toRawBits() == z.toRawBits()) &&
            (count < 4 || previous[3].toRawBits() == w.toRawBits())
        ) return false

        // RuntimeShader copies the array during the call, so moving origins need no new array.
        val next = previous?.takeIf { it.size == count } ?: FloatArray(count)
        next[0] = x
        if (count >= 2) next[1] = y
        if (count >= 3) next[2] = z
        if (count >= 4) next[3] = w
        try {
            shader.setFloatUniform(name, next)
        } catch (failure: Throwable) {
            values.remove(name)
            throw failure
        }
        if (previous !== next) values[name] = next
        return true
    }
}

package org.litvin.ui.expiry

import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Image
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.net.URI
import javax.imageio.ImageIO
import javax.swing.text.Element
import javax.swing.text.View
import javax.swing.text.html.HTML
import javax.swing.text.html.HTMLEditorKit
import javax.swing.text.html.ImageView
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The images of the "What's new" page (B-54, site task 108). The `<img>` tag has the logical size in `width` and
 * `height`. On a scaled screen (for example 125 %), the image gets a smooth copy at the pixel size of the screen,
 * and this copy shows 1:1 in screen pixels. Thus a 2x image (1092 px for 546 logical px) is sharp, and a 1x image is
 * smooth, not jagged. The plain [ImageView] scales the image with no smoothing, so each 4th pixel row and column
 * shows twice at 125 %.
 *
 * Only local files show (the loader puts each image in a temporary file). An image that does not read shows as the
 * plain [ImageView].
 */
internal class SharpImageView(element: Element, private val source: BufferedImage) : View(element) {
    private val logicalWidth = attribute(HTML.Attribute.WIDTH) ?: source.width
    private val logicalHeight = attribute(HTML.Attribute.HEIGHT) ?: source.height

    /** The copy for the last screen size, so a repaint at the same scale does not scale again. */
    private var copy: BufferedImage? = null

    override fun getPreferredSpan(axis: Int): Float = (if (axis == X_AXIS) logicalWidth else logicalHeight).toFloat()

    /** The image stands on the baseline of the line, as with the plain [ImageView]. */
    override fun getAlignment(axis: Int): Float = if (axis == Y_AXIS) 1f else super.getAlignment(axis)

    override fun modelToView(pos: Int, a: Shape, b: javax.swing.text.Position.Bias): Shape {
        val r = a.bounds
        if (pos > startOffset) r.x += r.width
        r.width = 0
        return r
    }

    override fun viewToModel(x: Float, y: Float, a: Shape, bias: Array<javax.swing.text.Position.Bias>): Int {
        bias[0] = javax.swing.text.Position.Bias.Forward
        val r = a.bounds
        return if (x < r.x + r.width / 2f) startOffset else endOffset
    }

    override fun paint(g: Graphics, allocation: Shape) {
        val g2 = g as Graphics2D
        val area = allocation.bounds
        val transform = g2.transform
        // The scale of the screen (1.25 at 125 %). Only a plain scale and a move are expected here.
        val scaleX = transform.scaleX
        val scaleY = transform.scaleY
        val width = max(1, (logicalWidth * scaleX).roundToInt())
        val height = max(1, (logicalHeight * scaleY).roundToInt())
        val image = copy?.takeIf { it.width == width && it.height == height }
            ?: scaled(source, width, height).also { copy = it }
        // The top left corner in screen pixels, rounded to a whole pixel, so the copy shows 1:1.
        val corner = transform.transform(java.awt.geom.Point2D.Double(area.x.toDouble(), area.y.toDouble()), null)
        g2.transform = AffineTransform.getTranslateInstance(corner.x.roundToInt().toDouble(), corner.y.roundToInt().toDouble())
        try {
            g2.drawImage(image, 0, 0, null)
        } finally {
            g2.transform = transform
        }
    }

    private fun attribute(name: HTML.Attribute): Int? =
        (element.attributes.getAttribute(name) as? String)?.trim()?.toIntOrNull()?.takeIf { it > 0 }

    companion object {
        /**
         * A smooth copy of [source] at [width] x [height]. A smaller copy averages the area of each pixel (sharp small
         * text, no steps). A larger copy uses bicubic interpolation.
         */
        fun scaled(source: BufferedImage, width: Int, height: Int): BufferedImage {
            val out = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
            val g = out.createGraphics()
            try {
                if (width == source.width && height == source.height) {
                    g.drawImage(source, 0, 0, null)
                } else if (width <= source.width && height <= source.height) {
                    g.drawImage(source.getScaledInstance(width, height, Image.SCALE_AREA_AVERAGING), 0, 0, null)
                } else {
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
                    g.drawImage(source, 0, 0, width, height, null)
                }
            } finally {
                g.dispose()
            }
            return out
        }

        /** Reads the local image of `src`, or null. */
        fun read(element: Element): BufferedImage? = try {
            val src = element.attributes.getAttribute(HTML.Attribute.SRC) as? String
            val uri = src?.let { URI(it) }?.takeIf { it.scheme.equals("file", ignoreCase = true) }
            uri?.let { ImageIO.read(it.toURL()) }
        } catch (_: Exception) {
            null
        }
    }
}

/** The view factory of the "What's new" page: [SharpImageView] for each image, the plain views for the rest. */
internal object SharpImageFactory : HTMLEditorKit.HTMLFactory() {
    override fun create(element: Element): View {
        if (element.attributes.getAttribute(javax.swing.text.StyleConstants.NameAttribute) == HTML.Tag.IMG) {
            SharpImageView.read(element)?.let { return SharpImageView(element, it) }
            return ImageView(element)
        }
        return super.create(element)
    }
}

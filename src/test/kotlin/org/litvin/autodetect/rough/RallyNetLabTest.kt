package org.litvin.autodetect.rough

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The Kotlin rally net against PyTorch (A191): m1015 (singles) and m1001 (doubles) of the lab, the 3 seeds of the app
 * model [RoughPipeline.RALLY_FILE] (now basedelta-r4: the references of S3 ws/s3/sound/final/ref_r4.py in
 * ref/rally_<m>_r4; the tag comes from the file name). Both matches are training matches of r4: the test checks the
 * equality, it is not a measure. The
 * input parts are the lab features by second before the standardization. Bars: the model input X of each seed differs
 * by 1e-3 or less; the probability differs from PyTorch on the CPU (float64, prob_f64.npy) by 1e-4 or less. The
 * difference to the lab float32 run (prob.npy: CUDA for r3, CPU for r4) is printed as information. Skipped with no lab folder.
 */
class RallyNetLabTest {
    private val a191 = File(System.getProperty("bananashot.roughLab", "D:/bananashot-lab/ws/s5/a191"))

    @Test
    fun `the rally probability is the PyTorch probability`() {
        val model = File(a191, "models/${RoughPipeline.RALLY_FILE}")
        val tag = RoughPipeline.RALLY_FILE.removePrefix("rally_basedelta_").removeSuffix(".json")
        assumeTrue(model.isFile && File(a191, "ref/rally_m1015_$tag/prob_f64.npy").isFile, "no lab reference folder")
        val net = RallyNet.load(model)
        for (m in listOf("m1015", "m1001")) check(net, File(a191, "ref/rally_${m}_$tag"), m)
    }

    private fun check(net: RallyNet, ref: File, m: String) {
        val parts = net.feats.map { Npy.read2(File(ref, "raw_$it.npy")) }
        val std = parts.map { RallyNet.standardize(it) }
        var worstX = 0.0
        for (k in 0 until 3) {
            val x = net.stack(std, net.prepOf(k))
            val labX = Npy.read2(File(ref, "X_s$k.npy"))
            for (i in labX.indices) for (c in labX[i].indices) worstX = maxOf(worstX, abs(labX[i][c] - x[i][c]).toDouble())
        }
        val prob = net.prob(parts)
        val labP = Npy.read1(File(ref, "prob_f64.npy"))
        val cudaP = Npy.read1(File(ref, "prob.npy"))
        var worstP = 0.0
        var worstCuda = 0.0
        for (i in labP.indices) {
            worstP = maxOf(worstP, abs(labP[i] - prob[i]).toDouble())
            worstCuda = maxOf(worstCuda, abs(cudaP[i] - prob[i]).toDouble())
        }
        println("rally net $m: largest X difference $worstX, prob difference $worstP (CPU float64), $worstCuda (lab float32) over ${labP.size} s")
        assertTrue(worstX <= 1e-3, "$m X difference $worstX")
        assertTrue(worstP <= 1e-4, "$m prob difference $worstP")
    }
}

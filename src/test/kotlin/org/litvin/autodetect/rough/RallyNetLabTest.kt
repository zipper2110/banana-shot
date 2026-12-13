package org.litvin.autodetect.rough

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The Kotlin rally net against PyTorch (A191): m1015 of the lab, the 3 seeds of "basedelta" (export_rally.py). The
 * input parts are the lab features by second before the standardization. Bars: the model input X of each seed differs
 * by 1e-3 or less; the probability differs from PyTorch on the CPU (float64, prob_f64.npy) by 1e-4 or less. The
 * difference to the lab run on CUDA (prob.npy, float32 cuDNN) is printed as information. Skipped with no lab folder.
 */
class RallyNetLabTest {
    private val a191 = File(System.getProperty("bananashot.roughLab", "D:/bananashot-lab/ws/s5/a191"))

    @Test
    fun `the rally probability is the PyTorch probability`() {
        val ref = File(a191, "ref/rally_m1015")
        val model = File(a191, "models/rally_basedelta.json")
        assumeTrue(model.isFile && File(ref, "prob_f64.npy").isFile, "no lab reference folder")
        val net = RallyNet.load(model)
        val parts = net.feats.map { Npy.read2(File(ref, "raw_$it.npy")) }
        val std = parts.map { RallyNet.standardize(it) }
        val x0 = net.stack(std, net.prepOf(0))
        val labX = Npy.read2(File(ref, "X_s0.npy"))
        var worstX = 0.0
        for (i in labX.indices) for (c in labX[i].indices) worstX = maxOf(worstX, abs(labX[i][c] - x0[i][c]).toDouble())
        val prob = net.prob(parts)
        val labP = Npy.read1(File(ref, "prob_f64.npy"))
        val cudaP = Npy.read1(File(ref, "prob.npy"))
        var worstP = 0.0
        var worstCuda = 0.0
        for (i in labP.indices) {
            worstP = maxOf(worstP, abs(labP[i] - prob[i]).toDouble())
            worstCuda = maxOf(worstCuda, abs(cudaP[i] - prob[i]).toDouble())
        }
        println("rally net: largest X difference $worstX, prob difference $worstP (CPU float64), $worstCuda (lab CUDA) over ${labP.size} s")
        assertTrue(worstX <= 1e-3, "X difference $worstX")
        assertTrue(worstP <= 1e-4, "prob difference $worstP")
    }
}

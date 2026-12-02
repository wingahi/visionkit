package com.wgh.visionkit.anomaly;

import com.wgh.visionkit.api.BackendInfo;
import com.wgh.visionkit.api.Mask;
import com.wgh.visionkit.segmentation.Blob;

import java.util.List;

/**
 * RPCA result.
 *
 * @param imageScore    defect ratio in {@code [0,1]}: defect pixels divided by image area
 * @param defectMask    binary defect mask at original image resolution
 * @param blobs         connected defect regions
 * @param sparseEnergy  sum of absolute sparse-component values over all tiles
 * @param iterations    maximum iteration count reached by any tile
 * @param converged     always {@code true} for a returned result; non-convergence is
 *                      reported by throwing {@code AlgorithmNotConvergedException}
 * @param backend       actual linear-algebra backend
 */
public record RpcaResult(float imageScore, Mask defectMask, List<Blob> blobs,
                         double sparseEnergy, int iterations, boolean converged,
                         BackendInfo backend) {
    public RpcaResult {
        blobs = List.copyOf(blobs);
    }
}

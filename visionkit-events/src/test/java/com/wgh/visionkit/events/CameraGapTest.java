package com.wgh.visionkit.events;

import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.flow.FlowEstimation;
import com.wgh.visionkit.flow.FlowField;
import com.wgh.visionkit.flow.FlowStatus;

import java.util.ArrayList;
import java.util.List;

/**
 * Measures the CAMERA_SHIFT false-positive rate for a large moving object versus
 * a real global displacement. Prints baseline (mean flow) and current rule counts.
 */
public final class CameraGapTest {
    public static void main(String[] args) {
        EventConfig config = EventConfig.builder()
                .camera(3.0, 0.2, 0.7, 1, 0.2)
                .build();
        int baselineObject = 0;
        int currentObject = 0;
        int baselineShift = 0;
        int currentShift = 0;
        for (int frame = 0; frame < 20; frame++) {
            FlowEstimation object = flow(70, 5.0);
            FlowEstimation shift = flow(100, 5.0);
            baselineObject += baselineFires(object, 3.0) ? 1 : 0;
            currentObject += new CameraRules.CameraShiftRule(config)
                    .onFrame(observation(frame, object)).size();
            baselineShift += baselineFires(shift, 3.0) ? 1 : 0;
            currentShift += new CameraRules.CameraShiftRule(config)
                    .onFrame(observation(frame, shift)).size();
        }
        System.out.println("CAMERA_SHIFT: objectMotion baseline=" + baselineObject + "/20"
                + " current=" + currentObject + "/20"
                + " | globalShift baseline=" + baselineShift + "/20"
                + " current=" + currentShift + "/20");
        if (currentObject != 0 || currentShift != 20) {
            throw new AssertionError("shift detector did not separate object motion from shift");
        }
    }

    private static FlowEstimation flow(int movingPoints, double dx) {
        int width = 100;
        int height = 100;
        float[] fx = new float[width * height];
        float[] fy = new float[width * height];
        List<Point2D> points = new ArrayList<>();
        List<FlowStatus> statuses = new ArrayList<>();
        int index = 0;
        for (int y = 5; y < height; y += 10) {
            for (int x = 5; x < width; x += 10) {
                points.add(new Point2D(x, y));
                statuses.add(FlowStatus.OK);
                if (index < movingPoints) {
                    fx[y * width + x] = (float) dx;
                }
                index++;
            }
        }
        return new FlowEstimation(new FlowField(width, height, fx, fy), points, statuses);
    }

    private static boolean baselineFires(FlowEstimation estimation, double threshold) {
        double sum = 0.0;
        int count = 0;
        for (int i = 0; i < estimation.points().size(); i++) {
            if (estimation.status().get(i) != FlowStatus.OK) {
                continue;
            }
            Point2D point = estimation.points().get(i);
            sum += estimation.field().dxAt(Math.round(point.x()), Math.round(point.y()));
            count++;
        }
        return count > 0 && Math.abs(sum / count) >= threshold;
    }

    private static FrameObservation observation(long frame, FlowEstimation flow) {
        return FrameObservation.builder(frame, frame * 100_000_000L, 100, 100)
                .flow(flow)
                .build();
    }
}

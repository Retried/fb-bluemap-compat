package dev.mw.fbbluemap.create;

import dev.mw.fbbluemap.mesh.Matrix;

import java.util.ArrayList;
import java.util.List;

/**
 * One curved connection between two Create train tracks, as Create keeps it in the block entity of the track it
 * starts from (all positions relative to that track), and the pieces it's drawn with.
 * <p>
 * The maths is Create's own (BezierConnection, VecHelper and TrackRenderer of Create 0.5.1, MIT licence,
 * Copyright (c) simibubi): the same curve, cut into the same pieces, each tie and rail piece placed and turned
 * the same way. Create does this on the client only, so it's repeated here for the server.
 */
public final class TrackCurve
{
    /** How far the rails are from the middle of the track: Create's, then Steam 'n' Rails' wide and narrow gauge */
    public static final double STANDARD_GAUGE = 0.965f;
    public static final double WIDE_GAUGE = STANDARD_GAUGE + 0.5;
    public static final double NARROW_GAUGE = STANDARD_GAUGE - 0.4375;

    final double[] start1, start2, axis1, axis2, normal1, normal2;
    final boolean girder;

    /** One piece of the curve: where its tie, its two rails and (with a girder) its girder parts go */
    public record Piece(double[] tie, double[] leftRail, double[] rightRail, double[] lightOffset,
                        double[][] girderBeams, double[][] girderCaps) { }

    private List<Piece> pieces;
    private double piecesGauge = Double.NaN;

    /**
     * @param start1 where the curve starts (Create's "Starts"), relative to the block entity's track
     * @param axis1  the direction it leaves the start in ("Axes")
     * @param normal1 the track's up at the start ("Normals")
     */
    public TrackCurve(double[] start1, double[] start2, double[] axis1, double[] axis2, double[] normal1, double[] normal2, boolean girder)
    {
        this.start1 = start1;
        this.start2 = start2;
        this.axis1 = axis1;
        this.axis2 = axis2;
        this.normal1 = normal1;
        this.normal2 = normal2;
        this.girder = girder;
    }

    public boolean hasGirder()
    {
        return girder;
    }

    /**
     * @param gauge distance of the rails from the middle, like {@link #STANDARD_GAUGE}
     * @return The pieces, worked out once (BlueMap's render threads may share the chunk this curve is in)
     */
    public synchronized List<Piece> pieces(double gauge)
    {
        List<Piece> result = pieces;
        if (result == null || piecesGauge != gauge)
        {
            result = bake(gauge);
            pieces = result;
            piecesGauge = gauge;
        }
        return result;
    }

    // ---- BezierConnection: the curve ----

    private double handleLength;
    private int segments;
    private float[] stepLUT;

    private void resolve()
    {
        double[] end1 = start1, end2 = start2;
        double[] a1 = normalize(axis1), a2 = normalize(axis2);
        determineHandles(end1, end2, a1, a2);
        double[] finish1 = add(scale(a1, handleLength), end1);
        double[] finish2 = add(scale(a2, handleLength), end2);

        int scanCount = 16;
        double length = 0;
        double[] previous = end1;
        for (int i = 0; i <= scanCount; i++)
        {
            float t = i / (float) scanCount;
            double[] result = bezier(end1, end2, finish1, finish2, t);
            length += distance(result, previous);
            previous = result;
        }

        segments = (int) (length * 2);
        stepLUT = new float[segments + 1];
        stepLUT[0] = 1;
        float combinedDistance = 0;
        previous = end1;
        for (int i = 0; i <= segments; i++)
        {
            float t = i / (float) segments;
            double[] result = bezier(end1, end2, finish1, finish2, t);
            if (i > 0)
            {
                combinedDistance += distance(result, previous) / length;
                stepLUT[i] = (float) (t / combinedDistance);
            }
            previous = result;
        }
    }

    private void determineHandles(double[] end1, double[] end2, double[] axis1, double[] axis2)
    {
        double[] up = { 0, 1, 0 };
        double[] cross1 = cross(axis1, up);
        double[] cross2 = cross(axis2, up);

        double a1 = Math.atan2(-axis2[2], -axis2[0]);
        double a2 = Math.atan2(axis1[2], axis1[0]);
        double angle = a1 - a2;

        float circle = 2 * (float) Math.PI;
        angle = (angle + circle) % circle;
        if (Math.abs(circle - angle) < Math.abs(angle))
        {
            angle = circle - angle;
        }

        if (equal(angle, 0))
        {
            double[] intersect = intersect(end1, end2, axis1, cross2);
            if (intersect != null)
            {
                double t = Math.abs(intersect[0]);
                double u = Math.abs(intersect[1]);
                double min = Math.min(t, u);
                double max = Math.max(t, u);
                if (min > 1.2 && max / min > 1 && max / min < 3)
                {
                    handleLength = max - min;
                    return;
                }
            }
            handleLength = distance(end2, end1) / 3;
            return;
        }

        double n = circle / angle;
        double factor = 4 / 3d * Math.tan(Math.PI / (2 * n));
        double[] intersect = intersect(end1, end2, cross1, cross2);
        if (intersect == null)
        {
            handleLength = distance(end2, end1) / 3;
            return;
        }
        double radius = Math.abs(intersect[1]);
        handleLength = radius * factor;
        if (equal(handleLength, 0))
        {
            handleLength = 1;
        }
    }

    private float segmentT(int index)
    {
        return index == segments ? 1 : index * stepLUT[index] / segments;
    }

    // ---- BezierConnection.getBakedSegments / getBakedGirders: the pieces ----

    private List<Piece> bake(double gauge)
    {
        resolve();
        // The track's block entity is at 0, 0, 0; pieces sit 3 pixels above the curve
        double[] offset = { 0, 3 / 16f, 0 };
        double[] end1 = add(start1, offset), end2 = add(start2, offset);
        // As in Create: the handles here use the axes as stored, not normalised
        double[] finish1 = add(scale(axis1, handleLength), end1);
        double[] finish2 = add(scale(axis2, handleLength), end2);

        List<Piece> result = new ArrayList<>(segments);
        double[][] previousRails = null;
        double[][][] previousGirder = null;
        for (int index = 0; index <= segments; index++)
        {
            float t = segmentT(index);
            double[] position = bezier(end1, end2, finish1, finish2, t);
            double[] derivative = normalize(bezierDerivative(end1, end2, finish1, finish2, t));
            double[] faceNormal = java.util.Arrays.equals(normal1, normal2) ? normal1 : slerp(t, normal1, normal2);
            double[] normal = normalize(cross(faceNormal, derivative));
            boolean end = index == 0 || index == segments;

            double[][] rails = { add(position, scale(normal, gauge)), sub(position, scale(normal, gauge)) };
            double[] railMiddle = scale(add(rails[0], rails[1]), .5);

            // Girder: top and bottom of the beam on each side
            double[] upNormal = cross(normalize(derivative), normal);
            double[] firstGirderOffset = scale(upNormal, -8 / 16f);
            double[] secondGirderOffset = scale(upNormal, -10 / 16f);
            double[] leftTop = add(add(position, scale(normal, 1)), firstGirderOffset);
            double[] rightTop = add(sub(position, scale(normal, 1)), firstGirderOffset);
            double[][][] girder = {
                    { leftTop, rightTop },
                    { add(leftTop, secondGirderOffset), add(rightTop, secondGirderOffset) }
            };

            if (previousRails == null)
            {
                previousRails = rails;
                previousGirder = girder;
                continue;
            }

            double[] previousMiddle = scale(add(previousRails[0], previousRails[1]), .5);
            double[] tieAngles = modelAngles(normal, sub(railMiddle, previousMiddle));
            double[] tie = new Matrix()
                    .translate(previousMiddle[0], previousMiddle[1], previousMiddle[2])
                    .rotateY(tieAngles[1]).rotateX(tieAngles[0]).rotateZ(tieAngles[2])
                    .translate(-1 / 2f, -2 / 16f - 1 / 256f, 0)
                    .values();

            float scale = end ? 2.2f : 2.1f;
            double[][] railTransforms = new double[2][];
            for (int side = 0; side < 2; side++)
            {
                double[] rail = rails[side];
                double[] previous = previousRails[side];
                double[] diff = sub(rail, previous);
                double[] angles = modelAngles(normal, diff);
                railTransforms[side] = new Matrix()
                        .translate(previous[0], previous[1], previous[2])
                        .rotateY(angles[1]).rotateX(angles[0]).rotateZ(angles[2])
                        .translate(0, -2 / 16f - 1 / 256f, -1 / 32f)
                        .scale(1, 1, (float) length(diff) * scale)
                        .values();
            }

            double[][] beams = new double[2][];
            double[][] caps = new double[4][];
            if (this.girder)
            {
                float girderScale = end ? 2.3f : 2.2f;
                double nudge = 2 / 16f + (index % 2 == 0 ? 1 : -1) / 2048f - 1 / 1024f;
                for (int side = 0; side < 2; side++)
                {
                    double[] currentBeam = scale(add(girder[0][side], girder[1][side]), .5);
                    double[] previousBeam = scale(add(previousGirder[0][side], previousGirder[1][side]), .5);
                    double[] beamDiff = sub(currentBeam, previousBeam);
                    double[] beamAngles = modelAngles(normal, beamDiff);
                    beams[side] = new Matrix()
                            .translate(previousBeam[0], previousBeam[1], previousBeam[2])
                            .rotateY(beamAngles[1]).rotateX(beamAngles[0]).rotateZ(beamAngles[2])
                            .translate(0, nudge, -1 / 32f)
                            .scale(1, 1, (float) length(beamDiff) * girderScale)
                            .values();
                    for (int top = 0; top < 2; top++)
                    {
                        double[] current = girder[top][side];
                        double[] previous = previousGirder[top][side];
                        double[] diff = sub(current, previous);
                        double[] capAngles = modelAngles(normal, diff);
                        caps[top * 2 + side] = new Matrix()
                                .translate(previous[0], previous[1], previous[2])
                                .rotateY(capAngles[1]).rotateX(capAngles[0]).rotateZ(capAngles[2])
                                .translate(0, nudge, -1 / 32f)
                                .scale(1, 1, (float) length(diff) * girderScale)
                                .values();
                    }
                }
            }

            result.add(new Piece(tie, railTransforms[0], railTransforms[1], railMiddle, beams, caps));
            previousRails = rails;
            previousGirder = girder;
        }
        return result;
    }

    /** TrackRenderer.getModelAngles: pitch, yaw and roll (radians) that turn a piece along diff, upright to normal */
    private static double[] modelAngles(double[] normal, double[] diff)
    {
        double diffX = diff[0], diffY = diff[1], diffZ = diff[2];
        double len = Math.sqrt((float) (diffX * diffX + diffZ * diffZ));
        double yaw = Math.atan2(diffX, diffZ);
        double pitch = Math.atan2(len, diffY) - Math.PI * .5;

        double[] yawPitchNormal = rotate(rotate(new double[] { 0, 1, 0 }, Math.toDegrees(pitch), 0), Math.toDegrees(yaw), 1);

        double signum = Math.signum(dot(yawPitchNormal, normal));
        if (Math.abs(signum) < 0.5f)
        {
            signum = distanceSquared(yawPitchNormal, normal) < 0.5f ? -1 : 1;
        }
        double d = dot(normalize(cross(diff, normal)), yawPitchNormal);
        double roll = Math.acos(Math.max(-1, Math.min(1, d))) * signum;
        return new double[] { pitch, yaw, roll };
    }

    // ---- VecHelper ----

    private static double[] bezier(double[] p1, double[] p2, double[] q1, double[] q2, float t)
    {
        double[] v1 = lerp(t, p1, q1);
        double[] v2 = lerp(t, q1, q2);
        double[] v3 = lerp(t, q2, p2);
        double[] inner1 = lerp(t, v1, v2);
        double[] inner2 = lerp(t, v2, v3);
        return lerp(t, inner1, inner2);
    }

    private static double[] bezierDerivative(double[] p1, double[] p2, double[] q1, double[] q2, float t)
    {
        return add(add(scale(p1, -3 * t * t + 6 * t - 3), scale(q1, 9 * t * t - 12 * t + 3)),
                add(scale(q2, -9 * t * t + 6 * t), scale(p2, 3 * t * t)));
    }

    /** As in Create (where the first sine's argument isn't multiplied by theta) */
    private static double[] slerp(float p, double[] from, double[] to)
    {
        double theta = Math.acos(dot(from, to));
        return scale(add(scale(from, Math.sin(1 - p) * theta), scale(to, Math.sin((float) (theta * p)))), 1 / Math.sin((float) theta));
    }

    /** Where the lines p1 + t*r and p2 + u*s meet, seen from above: {t, u}, or null if they're parallel */
    private static double[] intersect(double[] p1, double[] p2, double[] r, double[] s)
    {
        double[] qMinusP = sub(p2, p1);
        double rcs = r[0] * s[2] - r[2] * s[0];
        if (equal(rcs, 0))
        {
            return null;
        }
        double[] rDivRcs = scale(r, 1 / rcs);
        double[] sDivRcs = scale(s, 1 / rcs);
        double t = qMinusP[0] * sDivRcs[2] - qMinusP[2] * sDivRcs[0];
        double u = qMinusP[0] * rDivRcs[2] - qMinusP[2] * rDivRcs[0];
        return new double[] { t, u };
    }

    /** VecHelper.rotate: degrees about axis 0 (x), 1 (y) or 2 (z) */
    private static double[] rotate(double[] v, double degrees, int axis)
    {
        if (degrees == 0)
        {
            return v;
        }
        float angle = (float) (degrees / 180f * Math.PI);
        double sin = Math.sin(angle), cos = Math.cos(angle);
        double x = v[0], y = v[1], z = v[2];
        return switch (axis)
        {
            case 0 -> new double[] { x, y * cos - z * sin, z * cos + y * sin };
            case 1 -> new double[] { x * cos + z * sin, y, z * cos - x * sin };
            default -> new double[] { x * cos - y * sin, y * cos + x * sin, z };
        };
    }

    private static boolean equal(double a, double b)
    {
        return Math.abs(b - a) < 1.0E-5F;
    }

    private static double[] lerp(float p, double[] from, double[] to)
    {
        return add(from, scale(sub(to, from), p));
    }

    static double[] add(double[] a, double[] b)
    {
        return new double[] { a[0] + b[0], a[1] + b[1], a[2] + b[2] };
    }

    static double[] sub(double[] a, double[] b)
    {
        return new double[] { a[0] - b[0], a[1] - b[1], a[2] - b[2] };
    }

    static double[] scale(double[] a, double s)
    {
        return new double[] { a[0] * s, a[1] * s, a[2] * s };
    }

    private static double dot(double[] a, double[] b)
    {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static double[] cross(double[] a, double[] b)
    {
        return new double[] { a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0] };
    }

    private static double length(double[] a)
    {
        return Math.sqrt(dot(a, a));
    }

    private static double distance(double[] a, double[] b)
    {
        return length(sub(a, b));
    }

    private static double distanceSquared(double[] a, double[] b)
    {
        double[] d = sub(a, b);
        return dot(d, d);
    }

    /** Vec3.normalize: a vector too short to have a direction becomes zero */
    private static double[] normalize(double[] a)
    {
        double length = length(a);
        return length < 1.0E-4 ? new double[3] : scale(a, 1 / length);
    }
}

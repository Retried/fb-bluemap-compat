package dev.mw.fbbluemap.mesh;

/**
 * A 4x4 transform built up like Minecraft's PoseStack: each step applies before the ones already there (so
 * {@code translate(...).rotateY(...)} turns the model, then moves it). Rotations are right handed, in radians.
 */
public final class Matrix
{
    /** Row-major */
    private final double[] m = { 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1 };

    public Matrix translate(double x, double y, double z)
    {
        return multiply(new double[] { 1, 0, 0, x, 0, 1, 0, y, 0, 0, 1, z, 0, 0, 0, 1 });
    }

    public Matrix scale(double x, double y, double z)
    {
        return multiply(new double[] { x, 0, 0, 0, 0, y, 0, 0, 0, 0, z, 0, 0, 0, 0, 1 });
    }

    public Matrix rotateX(double angle)
    {
        double c = Math.cos(angle), s = Math.sin(angle);
        return multiply(new double[] { 1, 0, 0, 0, 0, c, -s, 0, 0, s, c, 0, 0, 0, 0, 1 });
    }

    public Matrix rotateY(double angle)
    {
        double c = Math.cos(angle), s = Math.sin(angle);
        return multiply(new double[] { c, 0, s, 0, 0, 1, 0, 0, -s, 0, c, 0, 0, 0, 0, 1 });
    }

    public Matrix rotateZ(double angle)
    {
        double c = Math.cos(angle), s = Math.sin(angle);
        return multiply(new double[] { c, -s, 0, 0, s, c, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1 });
    }

    /** @return The matrix, row-major, as {@link MeshEmitter#emit} takes it */
    public double[] values()
    {
        return m.clone();
    }

    private Matrix multiply(double[] b)
    {
        double[] r = new double[16];
        for (int row = 0; row < 4; row++)
        {
            for (int col = 0; col < 4; col++)
            {
                double sum = 0;
                for (int k = 0; k < 4; k++)
                {
                    sum += m[row * 4 + k] * b[k * 4 + col];
                }
                r[row * 4 + col] = sum;
            }
        }
        System.arraycopy(r, 0, m, 0, 16);
        return this;
    }
}

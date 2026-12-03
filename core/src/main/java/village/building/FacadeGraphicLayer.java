package village.building;

/** Cardinal facade plane, metric centre, size and radians about the facade normal. */
public final class FacadeGraphicLayer {
    public enum Shape { BANDS, RECTANGLE, ELLIPSE, IMAGE }
    public Shape shape = Shape.RECTANGLE;
    public int side;
    public float plane, u, v, width = 1, height = 1, rotation;
    public int repeat = 1;
    public String color = "ffffff";
    public String textureHash = "";
}

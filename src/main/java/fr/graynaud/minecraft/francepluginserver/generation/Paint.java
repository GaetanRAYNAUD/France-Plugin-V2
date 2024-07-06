package fr.graynaud.minecraft.francepluginserver.generation;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Stroke;

public class Paint {

    public static final Paint BLUE = new Paint(Color.BLUE, 0);

    public static final Paint GREEN = new Paint(Color.GREEN, 0);

    private final Color color;

    private final Stroke stroke;

    public Paint(Color color) {
        this(color, 0f);
    }

    public Paint(Color color, float strokeWidth) {
        this(color, strokeWidth, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL);
    }

    public Paint(Color color, float strokeWidth, int cap, int join) {
        this.color = color;
        this.stroke = new BasicStroke(strokeWidth, cap, join);
    }

    public Color getColor() {
        return this.color;
    }

    public Stroke getStroke() {
        return this.stroke;
    }
}

package online.libang.glyph.api.shader;

import org.jetbrains.annotations.NotNull;

/**
 * A reserved marker signature: the input an extension's claim recognises. Registration fails when two extensions
 * reserve overlapping signatures on the same channel, so claims cannot silently steal each other's vertices.
 * Signatures on different channels are not compared.
 */
public sealed interface MarkerClaim {

    /**
     * @param redMin   inclusive lower bound of the vertex colour's red channel (0 to 255)
     * @param redMax   inclusive upper bound of the red channel
     * @param greenMin inclusive lower bound of the green channel
     * @param greenMax inclusive upper bound of the green channel
     * @param blueMin  inclusive lower bound of the blue channel
     * @param blueMax  inclusive upper bound of the blue channel
     * @return a vertex colour range reservation
     */
    static @NotNull MarkerClaim vertexColor(int redMin, int redMax, int greenMin, int greenMax, int blueMin, int blueMax) {
        return new VertexColor(redMin, redMax, greenMin, greenMax, blueMin, blueMax);
    }

    /**
     * @param red   red component of a texel signature stored in the claimed texture
     * @param green green component
     * @param blue  blue component
     * @return a texture signature reservation
     */
    static @NotNull MarkerClaim textureSignature(int red, int green, int blue) {
        return new TextureSignature(red, green, blue);
    }

    /**
     * @param other another reservation
     * @return whether both reserve a common signature on the same channel
     */
    boolean overlaps(@NotNull MarkerClaim other);

    /** Vertex colour channel ranges in 0 to 255. */
    record VertexColor(int redMin, int redMax, int greenMin, int greenMax, int blueMin, int blueMax) implements MarkerClaim {
        public VertexColor {
            range("red", redMin, redMax);
            range("green", greenMin, greenMax);
            range("blue", blueMin, blueMax);
        }

        private static void range(String channel, int min, int max) {
            if (min < 0 || max > 255 || min > max)
                throw new IllegalArgumentException("Invalid " + channel + " range " + min + ".." + max);
        }

        @Override
        public boolean overlaps(@NotNull MarkerClaim other) {
            return other instanceof VertexColor o
                    && redMin <= o.redMax && o.redMin <= redMax
                    && greenMin <= o.greenMax && o.greenMin <= greenMax
                    && blueMin <= o.blueMax && o.blueMin <= blueMax;
        }

        @Override
        public String toString() {
            return "vertex colour r" + redMin + ".." + redMax + " g" + greenMin + ".." + greenMax + " b" + blueMin + ".." + blueMax;
        }
    }

    /** An RGB texel signature identifying a claimed texture. */
    record TextureSignature(int red, int green, int blue) implements MarkerClaim {
        public TextureSignature {
            if ((red | green | blue) < 0 || red > 255 || green > 255 || blue > 255)
                throw new IllegalArgumentException("Invalid texture signature " + red + "," + green + "," + blue);
        }

        @Override
        public boolean overlaps(@NotNull MarkerClaim other) {
            return equals(other);
        }

        @Override
        public String toString() {
            return "texture signature " + red + "," + green + "," + blue;
        }
    }
}

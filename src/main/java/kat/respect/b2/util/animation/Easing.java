package kat.respect.b2.util.animation;

public enum Easing {
    LINEAR {
        @Override
        public double ease(double factor) {
            return factor;
        }
    },
    SINE_IN {
        @Override
        public double ease(double factor) {
            return 1 - Math.cos((factor * Math.PI) / 2);
        }
    },
    SINE_OUT {
        @Override
        public double ease(double factor) {
            return Math.sin((factor * Math.PI) / 2);
        }
    },
    SINE_IN_OUT {
        @Override
        public double ease(double factor) {
            return -(Math.cos(Math.PI * factor) - 1) / 2;
        }
    },
    CUBIC_IN {
        @Override
        public double ease(double factor) {
            return Math.pow(factor, 3);
        }
    },
    CUBIC_OUT {
        @Override
        public double ease(double factor) {
            return 1 - Math.pow(1 - factor, 3);
        }
    },
    CUBIC_IN_OUT {
        @Override
        public double ease(double factor) {
            return factor < 0.5 ? 4 * Math.pow(factor, 3) : 1 - Math.pow(-2 * factor + 2, 3) / 2;
        }
    },
    QUAD_IN {
        @Override
        public double ease(double factor) {
            return Math.pow(factor, 2);
        }
    },
    QUAD_OUT {
        @Override
        public double ease(double factor) {
            return 1 - (1 - factor) * (1 - factor);
        }
    },
    QUAD_IN_OUT {
        @Override
        public double ease(double factor) {
            return factor < 0.5 ? 8 * Math.pow(factor, 4) : 1 - Math.pow(-2 * factor + 2, 4) / 2;
        }
    },
    CIRC_IN_OUT {
        @Override
        public double ease(double factor) {
            return factor < 0.5 ? (1 - Math.sqrt(1 - Math.pow(2 * factor, 2))) / 2 : (Math.sqrt(1 - Math.pow(-2 * factor + 2, 2)) + 1) / 2;
        }
    },
    BACK_OUT {
        @Override
        public double ease(double factor) {
            double c1 = 1.70158;
            double c3 = c1 + 1;
            return 1 + c3 * Math.pow(factor - 1, 3) + c1 * Math.pow(factor - 1, 2);
        }
    };

    public abstract double ease(double factor);
}

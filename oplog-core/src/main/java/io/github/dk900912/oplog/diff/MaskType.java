package io.github.dk900912.oplog.diff;

import org.jspecify.annotations.Nullable;

/**
 * Built-in masking strategies applied to sensitive values in diff output.
 *
 * @author dukui
 */
public enum MaskType implements ValueMasker {

    NONE {
        @Override
        @Nullable
        public Object mask(@Nullable Object value) {
            return value;
        }
    },

    PASSWORD {
        @Override
        @Nullable
        public Object mask(@Nullable Object value) {
            return value == null ? null : "***";
        }
    },

    PHONE {
        @Override
        @Nullable
        public Object mask(@Nullable Object value) {
            if (value == null) {
                return null;
            }
            String s = String.valueOf(value);
            if (s.length() <= 7) {
                return maskMiddle(s, 1, 1);
            }
            return s.substring(0, 3) + "****" + s.substring(s.length() - 4);
        }
    },

    ID_CARD {
        @Override
        @Nullable
        public Object mask(@Nullable Object value) {
            if (value == null) {
                return null;
            }
            String s = String.valueOf(value);
            if (s.length() <= 8) {
                return maskMiddle(s, 2, 2);
            }
            return s.substring(0, 4) + "*".repeat(s.length() - 8) + s.substring(s.length() - 4);
        }
    },

    EMAIL {
        @Override
        @Nullable
        public Object mask(@Nullable Object value) {
            if (value == null) {
                return null;
            }
            String s = String.valueOf(value);
            int at = s.indexOf('@');
            if (at <= 0) {
                return maskMiddle(s, 1, 1);
            }
            String local = s.substring(0, at);
            String domain = s.substring(at);
            if (local.length() == 1) {
                return "*" + domain;
            }
            return local.charAt(0) + "***" + domain;
        }
    },

    BANK_CARD {
        @Override
        @Nullable
        public Object mask(@Nullable Object value) {
            if (value == null) {
                return null;
            }
            String s = String.valueOf(value);
            if (s.length() <= 8) {
                return maskMiddle(s, 2, 2);
            }
            return s.substring(0, 4) + " **** **** " + s.substring(s.length() - 4);
        }
    };

    @Override
    @Nullable
    public abstract Object mask(@Nullable Object value);

    private static String maskMiddle(String s, int prefix, int suffix) {
        if (s.length() <= prefix + suffix) {
            return "***";
        }
        return s.substring(0, prefix) + "*".repeat(Math.max(3, s.length() - prefix - suffix))
                + s.substring(s.length() - suffix);
    }
}

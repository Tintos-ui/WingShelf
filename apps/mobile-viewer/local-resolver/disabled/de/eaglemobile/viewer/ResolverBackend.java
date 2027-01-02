package de.eaglemobile.viewer;

final class ResolverBackend {
    static boolean accepts(String url) { return false; }
    static LocalResolver create(android.content.Context context, String url) throws java.io.IOException {
        throw new java.io.IOException("Page resolver omitted from this build");
    }
}

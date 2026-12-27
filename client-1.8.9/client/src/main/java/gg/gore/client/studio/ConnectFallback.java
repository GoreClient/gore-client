package gg.gore.client.studio;

/** Tells the connecting screen that DNS gave no answer and the plain name is being tried. */
public interface ConnectFallback {
    void gore$dnsFailed(String host);
}

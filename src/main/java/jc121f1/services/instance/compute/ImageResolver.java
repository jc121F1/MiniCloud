package jc121f1.services.instance.compute;

/** Backends that support image selection resolve an approved reference before instance reservation. */
public interface ImageResolver {
    String resolveImage(String reference);
}

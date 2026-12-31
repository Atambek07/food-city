package kg.foodcity.core.file;

/** Новое фото сохранено по адресу {@code url}; после коммита Thumbnails делает его уменьшенную копию. */
public record ImageSaved(String url) {
}

package io.github.heartfire.policytong.policy.ingestion;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** 固定清单哈希，原件按清单逐个校验。 */
public record ManifestValidationInput(String datasetRoot, String manifestPath, String manifestSha256,
                                      String recipeVersion) {
    public static final String RECIPE = "manifest-validation-v1";

    public static ManifestValidationInput capture(Path root, Path manifest) throws IOException {
        Path realRoot = root.toRealPath();
        if (!Files.isDirectory(realRoot)) {
            throw new IllegalArgumentException("数据集路径必须是目录");
        }
        Path realManifest = (manifest.isAbsolute() ? manifest : realRoot.resolve(manifest)).toRealPath();
        return new ManifestValidationInput(realRoot.toString(), realManifest.toString(), fileHash(realManifest), RECIPE);
    }

    public boolean matchesCurrentManifest() throws IOException {
        return RECIPE.equals(recipeVersion) && manifestSha256 != null
                && manifestSha256.equals(fileHash(Path.of(manifestPath)));
    }

    private static String fileHash(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (var input = new DigestInputStream(Files.newInputStream(file), digest)) {
                input.transferTo(java.io.OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

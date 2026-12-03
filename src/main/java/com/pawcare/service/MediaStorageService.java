package com.pawcare.service;

import com.pawcare.config.AppConfig;
import com.pawcare.exception.ApiException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Service de stockage sécurisé des photos dans un répertoire externe au WAR.
 * Vérifie le type MIME réel (magic bytes), limite la taille et génère un nom UUID.
 */
public class MediaStorageService {

    private static final Logger LOGGER = Logger.getLogger(MediaStorageService.class.getName());

    private static final long MAX_FILE_SIZE_BYTES = 5L * 1024 * 1024; // 5 Mo
    private static final Set<String> ALLOWED_MIME_TYPES = Set.of("image/jpeg", "image/png");

    // Magic bytes JPEG: FF D8 FF, PNG: 89 50 4E 47 0D 0A 1A 0A
    private static final byte[] JPEG_MAGIC = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG_MAGIC = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    private final Path storageDir;

    public MediaStorageService() {
        this(AppConfig.getInstance().getMediaDir());
    }

    public MediaStorageService(Path storageDir) {
        this.storageDir = Objects.requireNonNull(storageDir, "storageDir ne doit pas être null").toAbsolutePath().normalize();
    }

    /**
     * Stocke un fichier image après vérification du type MIME réel et de la taille.
     * @param inputStream flux du fichier uploadé
     * @param declaredContentType type MIME déclaré par le client (non fiable)
     * @param originalFileName nom de fichier original (utilisé uniquement pour l'extension)
     * @param fileSize taille déclarée en octets (-1 si inconnue)
     * @return le nom de fichier UUID généré côté serveur (ex: "a1b2c3d4.jpg")
     */
    public String store(InputStream inputStream, String declaredContentType, String originalFileName, long fileSize) {
        Objects.requireNonNull(inputStream, "inputStream ne doit pas être null");

        // Vérification préliminaire de la taille déclarée
        if (fileSize > MAX_FILE_SIZE_BYTES) {
            throw ApiException.badRequest("Le fichier dépasse la taille maximale autorisée de 5 Mo.");
        }

        try {
            // Lire les premiers octets pour détecter le type réel
            byte[] header = inputStream.readNBytes(8);
            if (header.length < 3) {
                throw ApiException.badRequest("Fichier trop petit ou vide.");
            }

            String detectedMime = detectMimeType(header);
            if (detectedMime == null) {
                throw ApiException.badRequest("Type de fichier non autorisé. Seuls JPEG et PNG sont acceptés.");
            }

            String extension = "image/jpeg".equals(detectedMime) ? ".jpg" : ".png";
            String safeFileName = UUID.randomUUID() + extension;

            // Créer le répertoire s'il n'existe pas
            Files.createDirectories(storageDir);

            Path targetPath = storageDir.resolve(safeFileName).normalize();

            // Protection contre path traversal
            if (!targetPath.startsWith(storageDir)) {
                throw ApiException.badRequest("Nom de fichier invalide.");
            }

            // Écrire le fichier : d'abord le header déjà lu, puis le reste du stream
            Path tempFile = storageDir.resolve(UUID.randomUUID() + ".tmp");
            try {
                Files.write(tempFile, header);
                try (var remainingStream = inputStream) {
                    long copied = 0;
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = remainingStream.read(buffer)) != -1) {
                        copied += read;
                        if (Files.size(tempFile) + read > MAX_FILE_SIZE_BYTES) {
                            Files.deleteIfExists(tempFile);
                            throw ApiException.badRequest("Le fichier dépasse la taille maximale autorisée de 5 Mo.");
                        }
                        Files.write(tempFile, java.util.Arrays.copyOf(buffer, read),
                                java.nio.file.StandardOpenOption.APPEND);
                    }
                }

                if (Files.size(tempFile) > MAX_FILE_SIZE_BYTES) {
                    Files.deleteIfExists(tempFile);
                    throw ApiException.badRequest("Le fichier dépasse la taille maximale autorisée de 5 Mo.");
                }

                Files.move(tempFile, targetPath, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tempFile);
            }

            LOGGER.log(Level.FINE, "Photo stockée : {0} ({1})", new Object[]{safeFileName, detectedMime});
            return safeFileName;

        } catch (ApiException ex) {
            throw ex;
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, "Erreur lors du stockage de la photo", ex);
            throw ApiException.internalError("Erreur lors du stockage de la photo.");
        }
    }

    /**
     * Résout le chemin absolu d'un fichier stocké, avec protection path traversal.
     */
    public Path resolve(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            throw ApiException.badRequest("Nom de fichier manquant.");
        }
        // Extraire uniquement le nom de fichier (pas de sous-dossier)
        String baseName = Path.of(fileName).getFileName().toString();
        Path resolved = storageDir.resolve(baseName).normalize();
        if (!resolved.startsWith(storageDir)) {
            throw ApiException.badRequest("Nom de fichier invalide.");
        }
        return resolved;
    }

    /**
     * Détecte le type MIME réel à partir des magic bytes.
     */
    static String detectMimeType(byte[] header) {
        if (header.length >= JPEG_MAGIC.length && startsWith(header, JPEG_MAGIC)) {
            return "image/jpeg";
        }
        if (header.length >= PNG_MAGIC.length && startsWith(header, PNG_MAGIC)) {
            return "image/png";
        }
        return null;
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    public Path getStorageDir() {
        return storageDir;
    }

    /** Moves a validated upload to a stable per-animal name and returns that name. */
    public String assignAnimalPhoto(long animalId, String storedFileName) {
        if (animalId <= 0) throw ApiException.badRequest("L'identifiant de l'animal est invalide.");
        Path source = resolve(storedFileName);
        if (!Files.isRegularFile(source)) throw ApiException.badRequest("La photo envoyée est introuvable.");
        String extension = storedFileName.toLowerCase().endsWith(".png") ? ".png" : ".jpg";
        String targetName = "animal-" + animalId + extension;
        Path target = resolve(targetName);
        try {
            Files.createDirectories(storageDir);
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
            String otherName = "animal-" + animalId + (".png".equals(extension) ? ".jpg" : ".png");
            if (!otherName.equals(targetName)) Files.deleteIfExists(resolve(otherName));
            return targetName;
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, "Erreur lors de l'enregistrement de la photo animal", ex);
            throw ApiException.internalError("Erreur lors du stockage de la photo.");
        }
    }

    /** Returns the stored file name when this animal has a JPEG or PNG photo. */
    public String findAnimalPhoto(long animalId) {
        if (animalId <= 0) return null;
        String jpeg = "animal-" + animalId + ".jpg";
        String png = "animal-" + animalId + ".png";
        if (Files.isRegularFile(resolve(jpeg))) return jpeg;
        if (Files.isRegularFile(resolve(png))) return png;
        return null;
    }
}

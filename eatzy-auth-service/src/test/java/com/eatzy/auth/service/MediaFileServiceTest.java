package com.eatzy.auth.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.eatzy.auth.domain.MediaFile;
import com.eatzy.auth.domain.User;
import com.eatzy.auth.repository.*;
import com.eatzy.common.exception.IdInvalidException;

import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

class MediaFileServiceTest {
    static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2, 3};
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0};

    final MediaFileRepository files = mock(MediaFileRepository.class);
    final UserRepository users = mock(UserRepository.class);
    final MediaFileService service =
            new MediaFileService(files, users, "https://api.example.test/ ".trim());

    @BeforeEach
    void setup() {
        when(users.findByEmail("owner@example.test")).thenReturn(User.builder().id(7L).build());
    }

    MediaFile saved() {
        var file = ArgumentCaptor.forClass(MediaFile.class);
        verify(files).save(file.capture());
        return file.getValue();
    }

    @Test
    void aPictureGetsAFullAddressThatFitsWhereAddressesAreStored() throws Exception {
        var stored = service.store("owner@example.test", "driver/12", JPEG);
        var file = saved();
        assertThat(stored.url())
                .isEqualTo("https://api.example.test/api/v1/files/" + file.getId())
                .hasSizeLessThan(255);
        assertThat(file.getId()).matches("[0-9a-f-]{36}");
        assertThat(file.getContentType()).isEqualTo("image/jpeg");
        assertThat(file.getFolder()).isEqualTo("driver/12");
        assertThat(file.getOwner().getId()).isEqualTo(7L);
        assertThat(file.getSizeBytes()).isEqualTo(JPEG.length);
    }

    @Test
    void theTypeComesFromTheContent() {
        byte[] webp = "RIFF1234WEBPVP8 ".getBytes(StandardCharsets.US_ASCII);
        assertThat(MediaFileService.typeOf(JPEG)).contains("image/jpeg");
        assertThat(MediaFileService.typeOf(PNG)).contains("image/png");
        assertThat(MediaFileService.typeOf(webp)).contains("image/webp");
    }

    @Test
    void anythingThatIsNotAPictureIsRefused() {
        for (String text :
                new String[] {"<svg onload=alert(1)>", "<html><script>", "GIF89a", "%PDF-1.7", "x"})
            assertThatExceptionOfType(IdInvalidException.class)
                    .isThrownBy(
                            () ->
                                    service.store(
                                            "owner@example.test",
                                            "dishes",
                                            text.getBytes(StandardCharsets.US_ASCII)))
                    .withMessageContaining("Only JPEG, PNG and WebP");
        verify(files, never()).save(any());
    }

    @Test
    void emptyAndTooLargeFilesAreRefused() {
        byte[] large = Arrays.copyOf(JPEG, MediaFileService.MAX_BYTES + 1);
        for (byte[] content : new byte[][] {null, new byte[0], large})
            assertThatExceptionOfType(IdInvalidException.class)
                    .isThrownBy(() -> service.store("owner@example.test", null, content));
        verify(files, never()).save(any());
    }

    @Test
    void theFolderIsOnlyALabel() throws Exception {
        service.store("owner@example.test", "../../<b>", PNG);
        assertThat(saved().getFolder()).isEqualTo("//b").doesNotContain(".", "<");
    }
}

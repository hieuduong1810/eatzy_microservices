package com.eatzy.auth.repository;

import com.eatzy.auth.domain.MediaFile;

import org.springframework.data.jpa.repository.JpaRepository;

public interface MediaFileRepository extends JpaRepository<MediaFile, String> {}

-- Eatzy LOCAL DEVELOPMENT snapshot, 2026-11-05. Import ONLY into empty databases.
-- All account passwords: EatzyDev123! (development only). Sessions/OTP invalidated.
-- Historical outbox deliveries suppressed; pending historical Saga commands paused until 2099.
-- No source database was modified to produce this file.

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!40101 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

CREATE DATABASE /*!32312 IF NOT EXISTS*/ `eatzy_auth_db` /*!40100 DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_uca1400_ai_ci */;

USE `eatzy_auth_db`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `addresses` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `address_line` text DEFAULT NULL,
  `label` varchar(255) DEFAULT NULL,
  `latitude` decimal(10,8) DEFAULT NULL,
  `longitude` decimal(11,8) DEFAULT NULL,
  `customer_id` bigint(20) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKq0roe5usabjpwwflsnuscjerx` (`customer_id`),
  CONSTRAINT `FKq0roe5usabjpwwflsnuscjerx` FOREIGN KEY (`customer_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `addresses` WRITE;
/*!40000 ALTER TABLE `addresses` DISABLE KEYS */;
/*!40000 ALTER TABLE `addresses` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `customer_profiles` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `date_of_birth` date DEFAULT NULL,
  `hometown` varchar(255) DEFAULT NULL,
  `user_id` bigint(20) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK_cw536j6opmbegf01k4hykv2vs` (`user_id`),
  CONSTRAINT `FK69orkdj1un5rh845ngvvmd1xs` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=16 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `customer_profiles` WRITE;
/*!40000 ALTER TABLE `customer_profiles` DISABLE KEYS */;
INSERT INTO `customer_profiles` VALUES
(1,'1995-06-15','TP. Hồ Chí Minh',18),
(2,'1998-03-22','Bình Dương',19),
(3,'1997-11-05','Đồng Nai',20),
(4,'2000-01-12','Long An',21),
(5,'1996-09-30','Tiền Giang',22),
(6,'1999-07-18','Bến Tre',23),
(7,'1994-12-25','Bà Rịa - Vũng Tàu',24),
(8,'2001-04-08','Tây Ninh',25),
(9,'1993-08-14','Bình Thuận',26),
(10,'2002-02-28','Cần Thơ',27),
(11,'1998-10-10','Nghệ An',28),
(12,'1997-05-05','Thanh Hóa',29),
(13,'2000-11-20','Đắk Lắk',30),
(14,'1995-01-30','Lâm Đồng',31),
(15,'1999-06-01','Quảng Ngãi',32);
/*!40000 ALTER TABLE `customer_profiles` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `driver_completed_trips` (
  `completed_at` datetime(6) NOT NULL,
  `driver_user_id` bigint(20) NOT NULL,
  `order_id` bigint(20) NOT NULL,
  PRIMARY KEY (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `driver_completed_trips` WRITE;
/*!40000 ALTER TABLE `driver_completed_trips` DISABLE KEYS */;
/*!40000 ALTER TABLE `driver_completed_trips` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `driver_geo_projections` (
  `user_id` bigint(20) NOT NULL,
  `projection_version` varchar(39) NOT NULL,
  `online` bit(1) NOT NULL,
  `latitude` decimal(10,8) DEFAULT NULL,
  `longitude` decimal(11,8) DEFAULT NULL,
  `observed_at` datetime(6) NOT NULL,
  `published` bit(1) NOT NULL,
  `next_attempt_at` datetime(6) NOT NULL,
  PRIMARY KEY (`user_id`),
  KEY `idx_driver_geo_due` (`published`,`next_attempt_at`,`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `driver_geo_projections` WRITE;
/*!40000 ALTER TABLE `driver_geo_projections` DISABLE KEYS */;
INSERT INTO `driver_geo_projections` VALUES
(17,'0000000000000000001:0000000000000000001',0x00,NULL,NULL,'1970-01-01 00:00:00.000000',0x01,'2026-11-05 15:40:27.616221');
/*!40000 ALTER TABLE `driver_geo_projections` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `driver_kyc_revisions` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `driver_profile_id` bigint(20) NOT NULL,
  `revision_number` bigint(20) NOT NULL,
  `base_revision_id` bigint(20) DEFAULT NULL,
  `pending_profile_id` bigint(20) DEFAULT NULL,
  `revision_status` varchar(16) NOT NULL,
  `lock_version` bigint(20) NOT NULL,
  `documents` longtext NOT NULL,
  `payload_schema` int(11) NOT NULL,
  `submitted_by` bigint(20) DEFAULT NULL,
  `submitted_at` datetime(6) NOT NULL,
  `reviewed_by` bigint(20) DEFAULT NULL,
  `reviewed_at` datetime(6) DEFAULT NULL,
  `review_reason` varchar(1000) DEFAULT NULL,
  `review_source` varchar(24) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_driver_kyc_revision` (`driver_profile_id`,`revision_number`),
  UNIQUE KEY `uk_driver_kyc_pending` (`pending_profile_id`),
  KEY `idx_driver_kyc_queue` (`revision_status`,`submitted_at`,`id`),
  CONSTRAINT `fk_driver_kyc_profile` FOREIGN KEY (`driver_profile_id`) REFERENCES `driver_profiles` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `driver_kyc_revisions` WRITE;
/*!40000 ALTER TABLE `driver_kyc_revisions` DISABLE KEYS */;
/*!40000 ALTER TABLE `driver_kyc_revisions` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `driver_profiles` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `average_rating` decimal(3,2) DEFAULT NULL,
  `bank_account_holder` varchar(255) DEFAULT NULL,
  `bank_account_image` varchar(255) DEFAULT NULL,
  `bank_account_number` varchar(255) DEFAULT NULL,
  `bank_account_rejection_reason` varchar(255) DEFAULT NULL,
  `bank_account_status` tinyint(4) DEFAULT NULL CHECK (`bank_account_status` between 0 and 2),
  `bank_branch` varchar(255) DEFAULT NULL,
  `bank_name` varchar(255) DEFAULT NULL,
  `cod_limit` decimal(10,2) DEFAULT NULL,
  `completed_trips` int(11) DEFAULT NULL,
  `criminal_record_image` varchar(255) DEFAULT NULL,
  `criminal_record_issue_date` date DEFAULT NULL,
  `criminal_record_number` varchar(255) DEFAULT NULL,
  `criminal_record_rejection_reason` varchar(255) DEFAULT NULL,
  `criminal_record_status` tinyint(4) DEFAULT NULL CHECK (`criminal_record_status` between 0 and 2),
  `current_latitude` decimal(10,8) DEFAULT NULL,
  `current_longitude` decimal(11,8) DEFAULT NULL,
  `driver_license_class` varchar(255) DEFAULT NULL,
  `driver_license_expiry` date DEFAULT NULL,
  `driver_license_image` varchar(255) DEFAULT NULL,
  `driver_license_number` varchar(255) DEFAULT NULL,
  `driver_license_rejection_reason` varchar(255) DEFAULT NULL,
  `driver_license_status` tinyint(4) DEFAULT NULL CHECK (`driver_license_status` between 0 and 2),
  `national_id_back` varchar(255) DEFAULT NULL,
  `national_id_front` varchar(255) DEFAULT NULL,
  `national_id_number` varchar(255) DEFAULT NULL,
  `national_id_rejection_reason` varchar(255) DEFAULT NULL,
  `national_id_status` tinyint(4) DEFAULT NULL CHECK (`national_id_status` between 0 and 2),
  `profile_photo` varchar(255) DEFAULT NULL,
  `profile_photo_rejection_reason` varchar(255) DEFAULT NULL,
  `profile_photo_status` tinyint(4) DEFAULT NULL CHECK (`profile_photo_status` between 0 and 2),
  `status` varchar(255) DEFAULT NULL,
  `tax_code` varchar(255) DEFAULT NULL,
  `vehicle_brand` varchar(255) DEFAULT NULL,
  `vehicle_details` varchar(255) DEFAULT NULL,
  `vehicle_insurance_expiry` date DEFAULT NULL,
  `vehicle_insurance_image` varchar(255) DEFAULT NULL,
  `vehicle_insurance_rejection_reason` varchar(255) DEFAULT NULL,
  `vehicle_insurance_status` tinyint(4) DEFAULT NULL CHECK (`vehicle_insurance_status` between 0 and 2),
  `vehicle_license_plate` varchar(255) DEFAULT NULL,
  `vehicle_model` varchar(255) DEFAULT NULL,
  `vehicle_photo` varchar(255) DEFAULT NULL,
  `vehicle_photo_rejection_reason` varchar(255) DEFAULT NULL,
  `vehicle_photo_status` tinyint(4) DEFAULT NULL CHECK (`vehicle_photo_status` between 0 and 2),
  `vehicle_registration_image` varchar(255) DEFAULT NULL,
  `vehicle_registration_rejection_reason` varchar(255) DEFAULT NULL,
  `vehicle_registration_status` tinyint(4) DEFAULT NULL CHECK (`vehicle_registration_status` between 0 and 2),
  `vehicle_type` varchar(255) DEFAULT NULL,
  `vehicle_year` int(11) DEFAULT NULL,
  `user_id` bigint(20) DEFAULT NULL,
  `reserved_order_id` bigint(20) DEFAULT NULL,
  `active_kyc_revision_id` bigint(20) DEFAULT NULL,
  `pending_kyc_revision_id` bigint(20) DEFAULT NULL,
  `next_kyc_revision_number` bigint(20) NOT NULL DEFAULT 0,
  `geo_projection_sequence` bigint(20) NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK_jefqm229den1fl199p9tt5ao0` (`user_id`),
  CONSTRAINT `FKqn29tvl9im463s414dfe9rctk` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=16 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `driver_profiles` WRITE;
/*!40000 ALTER TABLE `driver_profiles` DISABLE KEYS */;
INSERT INTO `driver_profiles` VALUES
(1,4.85,'Nguyen Van A','bank.jpg','0123456789',NULL,1,'Tan Binh Branch','Vietcombank',2000000.00,159,'criminal.jpg','2024-01-10','CR123456',NULL,1,10.87010000,106.80300000,'A1','2027-12-31','license.jpg','B123456789',NULL,1,'back.jpg','front.jpg','079203004455',NULL,1,'https://res.cloudinary.com/durzk8qz6/image/upload/v1771569675/yw3usunkpuo5mrbz9pic.jpg',NULL,1,'OFFLINE','1234567890','Yamaha','Yamaha Sirius 110cc','2026-05-20','insurance.jpg',NULL,1,'59X3-123.45','Sirius','vehicle_photo.jpg',NULL,1,'registration.jpg',NULL,1,'Motorbike',2020,17,NULL,NULL,NULL,0,1),
(2,4.50,'driver2',NULL,'0123456780',NULL,1,NULL,'Vietcombank',2000000.00,20,NULL,'2024-01-01','CR123450',NULL,1,10.77000000,106.67000000,'A1','2027-12-31',NULL,'B123456780',NULL,1,NULL,NULL,'079203004456',NULL,1,NULL,NULL,1,'UNAVAILABLE',NULL,'Honda','Honda Wave Alpha','2026-01-20',NULL,NULL,1,'59X3-100.00','Wave Alpha',NULL,NULL,1,NULL,NULL,1,'Motorbike',2019,33,NULL,NULL,NULL,0,0),
(3,4.55,'driver3',NULL,'0123456781',NULL,1,NULL,'Vietcombank',2000000.00,30,NULL,'2024-01-02','CR123451',NULL,1,10.78000000,106.68000000,'A1','2027-12-31',NULL,'B123456781',NULL,1,NULL,NULL,'079203004457',NULL,1,NULL,NULL,1,'AVAILABLE',NULL,'Yamaha','Yamaha Exciter','2026-02-20',NULL,NULL,1,'59X3-101.01','Exciter',NULL,NULL,1,NULL,NULL,1,'Motorbike',2020,34,NULL,NULL,NULL,0,0),
(4,4.60,'driver4',NULL,'0123456782',NULL,1,NULL,'Vietcombank',2000000.00,40,NULL,'2024-01-03','CR123452',NULL,1,10.79000000,106.69000000,'A1','2027-12-31',NULL,'B123456782',NULL,1,NULL,NULL,'079203004458',NULL,1,NULL,NULL,1,'OFFLINE',NULL,'Suzuki','Suzuki Raider','2026-03-20',NULL,NULL,1,'59X3-102.02','Raider',NULL,NULL,1,NULL,NULL,1,'Motorbike',2021,35,NULL,NULL,NULL,0,0),
(5,4.65,'driver5',NULL,'0123456783',NULL,1,NULL,'Vietcombank',2000000.00,50,NULL,'2024-01-04','CR123453',NULL,1,10.76000000,106.66000000,'A1','2027-12-31',NULL,'B123456783',NULL,1,NULL,NULL,'079203004459',NULL,1,NULL,NULL,1,'OFFLINE',NULL,'SYM','SYM Angel','2026-04-20',NULL,NULL,1,'59X3-103.03','Angel',NULL,NULL,1,NULL,NULL,1,'Motorbike',2019,36,NULL,NULL,NULL,0,0),
(6,4.70,'driver6',NULL,'0123456784',NULL,1,NULL,'Vietcombank',2000000.00,60,NULL,'2024-01-05','CR123454',NULL,1,10.75000000,106.65000000,'A1','2027-12-31',NULL,'B123456784',NULL,1,NULL,NULL,'079203004460',NULL,1,NULL,NULL,1,'OFFLINE',NULL,'Piaggio','Piaggio Liberty','2026-05-20',NULL,NULL,1,'59X3-104.04','Liberty',NULL,NULL,1,NULL,NULL,1,'Motorbike',2020,37,NULL,NULL,NULL,0,0),
(7,4.75,'driver7',NULL,'0123456785',NULL,1,NULL,'Vietcombank',2000000.00,70,NULL,'2024-01-06','CR123455',NULL,1,10.80000000,106.70000000,'A1','2027-12-31',NULL,'B123456785',NULL,1,NULL,NULL,'079203004461',NULL,1,NULL,NULL,1,'OFFLINE',NULL,'Vespa','Vespa Sprint','2026-06-20',NULL,NULL,1,'59X3-105.05','Sprint',NULL,NULL,1,NULL,NULL,1,'Motorbike',2021,38,NULL,NULL,NULL,0,0),
(8,4.80,'driver8',NULL,'0123456786',NULL,1,NULL,'Vietcombank',2000000.00,80,NULL,'2024-01-07','CR123456',NULL,1,10.75500000,106.65500000,'A1','2027-12-31',NULL,'B123456786',NULL,1,NULL,NULL,'079203004462',NULL,1,NULL,NULL,1,'OFFLINE',NULL,'Kymco','Kymco Like','2026-07-20',NULL,NULL,1,'59X3-106.06','Like',NULL,NULL,1,NULL,NULL,1,'Motorbike',2019,39,NULL,NULL,NULL,0,0),
(9,4.85,'driver9',NULL,'0123456787',NULL,1,NULL,'Vietcombank',2000000.00,90,NULL,'2024-01-08','CR123457',NULL,1,10.76500000,106.66500000,'A1','2027-12-31',NULL,'B123456787',NULL,1,NULL,NULL,'079203004463',NULL,1,NULL,NULL,1,'OFFLINE',NULL,'Honda','Honda Vision','2026-08-20',NULL,NULL,1,'59X3-107.07','Vision',NULL,NULL,1,NULL,NULL,1,'Motorbike',2020,40,NULL,NULL,NULL,0,0),
(10,4.90,'driver10',NULL,'0123456788',NULL,1,NULL,'Vietcombank',2000000.00,100,NULL,'2024-01-09','CR123458',NULL,1,10.77500000,106.67500000,'A1','2027-12-31',NULL,'B123456788',NULL,1,NULL,NULL,'079203004464',NULL,1,NULL,NULL,1,'OFFLINE',NULL,'Yamaha','Yamaha Janus','2026-09-20',NULL,NULL,1,'59X3-108.08','Janus',NULL,NULL,1,NULL,NULL,1,'Motorbike',2021,41,NULL,NULL,NULL,0,0),
(11,4.95,'driver11',NULL,'0123456789',NULL,1,NULL,'Vietcombank',2000000.00,110,NULL,'2024-01-10','CR123459',NULL,1,10.78500000,106.68500000,'A1','2027-12-31',NULL,'B123456789',NULL,1,NULL,NULL,'079203004465',NULL,1,NULL,NULL,1,'OFFLINE',NULL,'Suzuki','Suzuki Address','2026-10-20',NULL,NULL,1,'59X3-109.09','Address',NULL,NULL,1,NULL,NULL,1,'Motorbike',2019,42,NULL,NULL,NULL,0,0),
(12,4.10,'driver12',NULL,'01234567810',NULL,1,NULL,'Vietcombank',2000000.00,120,NULL,'2024-01-11','CR1234510',NULL,1,10.79500000,106.69500000,'A1','2027-12-31',NULL,'B1234567810',NULL,1,NULL,NULL,'079203004466',NULL,1,NULL,NULL,1,'OFFLINE',NULL,'SYM','SYM Attila','2026-11-20',NULL,NULL,1,'59X3-110.010','Attila',NULL,NULL,1,NULL,NULL,1,'Motorbike',2020,43,NULL,NULL,NULL,0,0),
(13,4.11,'driver13',NULL,'01234567811',NULL,1,NULL,'Vietcombank',2000000.00,130,NULL,'2024-01-12','CR1234511',NULL,1,10.74500000,106.64500000,'A1','2027-12-31',NULL,'B1234567811',NULL,1,NULL,NULL,'079203004467',NULL,1,NULL,NULL,1,'OFFLINE',NULL,'Piaggio','Piaggio Medley','2026-12-20',NULL,NULL,1,'59X3-111.011','Medley',NULL,NULL,1,NULL,NULL,1,'Motorbike',2021,44,NULL,NULL,NULL,0,0),
(14,4.11,'driver14',NULL,'01234567812',NULL,1,NULL,'Vietcombank',2000000.00,140,NULL,'2024-01-13','CR1234512',NULL,1,10.73500000,106.63500000,'A1','2027-12-31',NULL,'B1234567812',NULL,1,NULL,NULL,'079203004468',NULL,1,NULL,NULL,1,'OFFLINE',NULL,'Vespa','Vespa Primavera','2026-01-20',NULL,NULL,1,'59X3-112.012','Primavera',NULL,NULL,1,NULL,NULL,1,'Motorbike',2019,45,NULL,NULL,NULL,0,0),
(15,4.12,'driver15',NULL,'01234567813',NULL,1,NULL,'Vietcombank',2000000.00,150,NULL,'2024-01-14','CR1234513',NULL,1,10.81000000,106.71000000,'A1','2027-12-31',NULL,'B1234567813',NULL,1,NULL,NULL,'079203004469',NULL,1,NULL,NULL,1,'OFFLINE',NULL,'Kymco','Kymco Many','2026-02-20',NULL,NULL,1,'59X3-113.013','Many',NULL,NULL,1,NULL,NULL,1,'Motorbike',2020,46,NULL,NULL,NULL,0,0);
/*!40000 ALTER TABLE `driver_profiles` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `driver_reservations` (
  `driver_user_id` bigint(20) NOT NULL,
  `order_id` bigint(20) NOT NULL,
  `status` varchar(20) NOT NULL,
  `id` varchar(100) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKhfdc04fu3db6u76oo2vu623j2` (`driver_user_id`,`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `driver_reservations` WRITE;
/*!40000 ALTER TABLE `driver_reservations` DISABLE KEYS */;
/*!40000 ALTER TABLE `driver_reservations` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `email_verifications` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `email` varchar(255) DEFAULT NULL,
  `expires_at` datetime(6) DEFAULT NULL,
  `is_verified` bit(1) DEFAULT NULL,
  `otp_code` varchar(255) DEFAULT NULL,
  `verified_at` datetime(6) DEFAULT NULL,
  `user_id` bigint(20) DEFAULT NULL,
  `failed_attempts` int(11) NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `FKou1xuy3rdeao75p2x1v4v3xs` (`user_id`),
  CONSTRAINT `FKou1xuy3rdeao75p2x1v4v3xs` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `email_verifications` WRITE;
/*!40000 ALTER TABLE `email_verifications` DISABLE KEYS */;
/*!40000 ALTER TABLE `email_verifications` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `event_outbox` (
  `attempts` int(11) NOT NULL,
  `published` bit(1) NOT NULL,
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `next_attempt_at` datetime(6) DEFAULT NULL,
  `published_at` datetime(6) DEFAULT NULL,
  `topic` varchar(80) NOT NULL,
  `message_key` varchar(120) DEFAULT NULL,
  `payload_type` varchar(180) NOT NULL,
  `payload` longtext NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_event_outbox_due` (`published`,`next_attempt_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `event_outbox` WRITE;
/*!40000 ALTER TABLE `event_outbox` DISABLE KEYS */;
/*!40000 ALTER TABLE `event_outbox` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `flyway_schema_history` (
  `installed_rank` int(11) NOT NULL,
  `version` varchar(50) DEFAULT NULL,
  `description` varchar(200) NOT NULL,
  `type` varchar(20) NOT NULL,
  `script` varchar(1000) NOT NULL,
  `checksum` int(11) DEFAULT NULL,
  `installed_by` varchar(100) NOT NULL,
  `installed_on` timestamp NOT NULL DEFAULT current_timestamp(),
  `execution_time` int(11) NOT NULL,
  `success` tinyint(1) NOT NULL,
  PRIMARY KEY (`installed_rank`),
  KEY `flyway_schema_history_s_idx` (`success`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `flyway_schema_history` WRITE;
/*!40000 ALTER TABLE `flyway_schema_history` DISABLE KEYS */;
INSERT INTO `flyway_schema_history` VALUES
(1,'1','Owner-approved legacy adoption after restored-copy verification','BASELINE','Owner-approved legacy adoption after restored-copy verification',NULL,'root','2026-11-02 16:00:28',0,1),
(2,'2','revocable access session','SQL','V2__revocable_access_session.sql',-192652566,'root','2026-11-02 16:00:28',18,1),
(3,'3','otp cleanup indexes','SQL','V3__otp_cleanup_indexes.sql',-1394672142,'root','2026-11-02 16:00:28',37,1),
(4,'4','driver kyc revisions','SQL','V4__driver_kyc_revisions.sql',-1174443640,'root','2026-11-02 16:00:28',28,1),
(5,'5','driver geo projections','SQL','V5__driver_geo_projections.sql',258984337,'root','2026-11-02 16:00:28',22,1),
(6,'6','permission endpoint uniqueness','SQL','V6__permission_endpoint_uniqueness.sql',-248052564,'root','2026-11-02 16:00:28',20,1),
(7,'7','role name uniqueness','SQL','V7__role_name_uniqueness.sql',-744231345,'root','2026-11-02 16:00:28',17,1),
(8,'8','role write version','SQL','V8__role_write_version.sql',-2036724727,'root','2026-11-02 16:00:28',14,1),
(9,'9','permission write version','SQL','V9__permission_write_version.sql',-1961685825,'root','2026-11-02 16:00:28',15,1);
/*!40000 ALTER TABLE `flyway_schema_history` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `otp_deliveries` (
  `attempts` int(11) NOT NULL,
  `challenge_id` bigint(20) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `expires_at` datetime(6) NOT NULL,
  `lease_until` datetime(6) DEFAULT NULL,
  `next_attempt` datetime(6) NOT NULL,
  `version` bigint(20) NOT NULL,
  `status` varchar(16) NOT NULL,
  `id` varchar(36) NOT NULL,
  `encrypted_payload` text DEFAULT NULL,
  `lease_owner` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_otp_delivery_due` (`status`,`next_attempt`,`lease_until`),
  KEY `idx_otp_delivery_expiry` (`status`,`expires_at`),
  KEY `idx_otp_delivery_cleanup` (`status`,`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `otp_deliveries` WRITE;
/*!40000 ALTER TABLE `otp_deliveries` DISABLE KEYS */;
/*!40000 ALTER TABLE `otp_deliveries` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `permission_role` (
  `role_id` bigint(20) NOT NULL,
  `permission_id` bigint(20) NOT NULL,
  KEY `FK6mg4g9rc8u87l0yavf8kjut05` (`permission_id`),
  KEY `FK3vhflqw0lwbwn49xqoivrtugt` (`role_id`),
  CONSTRAINT `FK3vhflqw0lwbwn49xqoivrtugt` FOREIGN KEY (`role_id`) REFERENCES `roles` (`id`),
  CONSTRAINT `FK6mg4g9rc8u87l0yavf8kjut05` FOREIGN KEY (`permission_id`) REFERENCES `permissions` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `permission_role` WRITE;
/*!40000 ALTER TABLE `permission_role` DISABLE KEYS */;
INSERT INTO `permission_role` VALUES
(1,1),
(1,2),
(1,3),
(1,4),
(1,5),
(1,6),
(1,7),
(1,8),
(1,9),
(1,10),
(1,11),
(1,12),
(1,13),
(1,14),
(1,15),
(1,16),
(1,17),
(1,18),
(1,19),
(1,20),
(1,21),
(1,22),
(1,23),
(1,24),
(1,25),
(1,26),
(1,27),
(1,28),
(1,29),
(1,30),
(1,31),
(1,32),
(1,33),
(1,34),
(1,35),
(1,36),
(1,37),
(1,38),
(1,39),
(1,40),
(1,41),
(1,42),
(1,43),
(1,44),
(1,45),
(1,46),
(1,47),
(1,48),
(1,49),
(1,50),
(1,51),
(1,52),
(1,53),
(1,54),
(1,55),
(1,56),
(1,57),
(1,58),
(1,59),
(1,60),
(1,61),
(1,62),
(1,63),
(1,64),
(1,65),
(1,66),
(1,67),
(1,68),
(1,69),
(1,70),
(1,71),
(1,72),
(1,73),
(1,74),
(1,75),
(1,76),
(1,77),
(1,78),
(1,79),
(1,80),
(1,81),
(1,82),
(1,83),
(1,84),
(1,85),
(1,86),
(1,87),
(1,88),
(1,89),
(1,90),
(1,91),
(1,92),
(1,93),
(1,94),
(1,95),
(1,96),
(1,97),
(1,98),
(1,99),
(1,100),
(1,101),
(1,102),
(1,103),
(1,104),
(1,105),
(1,106),
(1,107),
(1,108),
(1,109),
(1,110),
(1,111),
(1,112),
(1,113),
(1,114),
(1,115),
(1,116),
(1,117),
(1,118),
(1,119),
(1,120),
(1,121),
(1,122),
(1,123),
(1,124),
(1,125),
(1,126),
(1,127),
(1,128),
(1,129),
(1,130),
(1,131),
(1,132),
(1,133),
(1,134),
(1,135),
(1,136),
(1,137),
(1,138),
(1,139),
(1,140),
(1,141),
(1,142),
(1,143),
(1,144),
(1,145),
(1,146),
(1,147),
(1,148),
(1,149),
(1,150),
(1,151),
(1,152),
(1,153),
(1,154),
(1,155),
(1,156),
(1,157),
(1,158),
(1,159),
(1,160),
(1,161),
(1,162),
(1,163),
(1,164),
(1,165),
(1,166),
(1,167),
(1,168),
(1,169),
(1,170),
(1,171),
(1,172),
(1,173),
(1,174),
(1,175),
(1,176),
(1,177),
(1,178),
(1,179),
(1,180),
(1,181),
(1,182),
(1,183),
(1,184),
(1,185),
(1,186),
(1,187),
(1,188),
(1,189),
(1,190),
(1,191),
(1,192),
(1,193),
(1,194),
(1,195),
(1,196),
(1,197),
(1,198),
(1,199),
(1,200),
(1,201),
(1,202),
(1,203),
(1,204),
(1,205),
(1,206),
(1,207),
(1,208),
(1,209),
(1,210),
(1,211),
(1,212),
(1,213),
(1,214),
(1,215),
(1,216),
(1,217),
(1,218),
(1,219),
(1,220),
(1,221),
(1,222),
(1,223),
(1,224),
(1,225),
(1,226),
(1,227),
(1,228),
(1,229),
(1,230),
(1,231),
(1,232),
(1,233),
(1,234),
(1,235),
(1,236),
(1,237),
(1,238),
(1,239),
(1,240),
(1,241),
(1,242),
(1,243),
(1,244),
(1,245),
(1,246),
(1,247),
(1,248),
(1,249),
(1,250),
(1,251),
(1,252),
(1,253),
(1,254),
(1,255),
(1,256),
(1,257),
(1,258),
(1,259),
(1,260),
(1,261),
(1,262),
(1,263),
(1,264),
(1,265),
(1,266),
(1,267),
(1,268),
(1,269),
(1,270),
(1,271),
(1,272),
(1,273),
(1,274),
(1,275),
(1,276),
(2,1),
(2,2),
(2,3),
(2,4),
(2,5),
(2,6),
(2,7),
(2,8),
(2,9),
(2,10),
(2,11),
(2,12),
(2,13),
(2,14),
(2,15),
(2,16),
(2,17),
(2,18),
(2,19),
(2,20),
(2,21),
(2,22),
(2,23),
(2,24),
(2,25),
(2,26),
(2,27),
(2,28),
(2,29),
(2,30),
(2,31),
(2,32),
(2,33),
(2,34),
(2,35),
(2,36),
(2,37),
(2,38),
(2,39),
(2,40),
(2,41),
(2,42),
(2,43),
(2,44),
(2,45),
(2,46),
(2,47),
(2,48),
(2,49),
(2,50),
(2,51),
(2,52),
(2,53),
(2,54),
(2,55),
(2,56),
(2,57),
(2,58),
(2,59),
(2,60),
(2,61),
(2,62),
(2,63),
(2,64),
(2,65),
(2,66),
(2,67),
(2,68),
(2,69),
(2,70),
(2,71),
(2,72),
(2,73),
(2,74),
(2,75),
(2,76),
(2,77),
(2,78),
(2,79),
(2,80),
(2,81),
(2,82),
(2,83),
(2,84),
(2,85),
(2,86),
(2,87),
(2,88),
(2,89),
(2,90),
(2,91),
(2,92),
(2,93),
(2,94),
(2,95),
(2,96),
(2,97),
(2,98),
(2,99),
(2,100),
(2,101),
(2,102),
(2,103),
(2,104),
(2,105),
(2,106),
(2,107),
(2,108),
(2,109),
(2,110),
(2,111),
(2,112),
(2,113),
(2,114),
(2,115),
(2,116),
(2,117),
(2,118),
(2,119),
(2,120),
(2,121),
(2,122),
(2,123),
(2,124),
(2,125),
(2,126),
(2,127),
(2,128),
(2,129),
(2,130),
(2,131),
(2,132),
(2,133),
(2,134),
(2,135),
(2,136),
(2,137),
(2,138),
(2,139),
(2,140),
(2,141),
(2,142),
(2,143),
(2,144),
(2,145),
(2,146),
(2,147),
(2,148),
(2,149),
(2,150),
(2,151),
(2,152),
(2,153),
(2,154),
(2,155),
(2,156),
(2,157),
(2,158),
(2,159),
(2,160),
(2,161),
(2,162),
(2,163),
(2,164),
(2,165),
(2,166),
(2,167),
(2,168),
(2,169),
(2,170),
(2,171),
(2,172),
(2,173),
(2,174),
(2,175),
(2,176),
(2,177),
(2,178),
(2,179),
(2,180),
(2,181),
(2,182),
(2,183),
(2,184),
(2,185),
(2,186),
(2,187),
(2,188),
(2,189),
(2,190),
(2,191),
(2,192),
(2,193),
(2,194),
(2,195),
(2,196),
(2,197),
(2,198),
(2,199),
(2,200),
(2,201),
(2,202),
(2,203),
(2,204),
(2,205),
(2,206),
(2,207),
(2,208),
(2,209),
(2,210),
(2,211),
(2,212),
(2,213),
(2,214),
(2,215),
(2,216),
(2,217),
(2,218),
(2,219),
(2,220),
(2,221),
(2,222),
(2,223),
(2,224),
(2,225),
(2,226),
(2,227),
(2,228),
(2,229),
(2,230),
(2,231),
(2,232),
(2,233),
(2,234),
(2,235),
(2,236),
(2,237),
(2,238),
(2,239),
(2,240),
(2,241),
(2,242),
(2,243),
(2,244),
(2,245),
(2,246),
(2,247),
(2,248),
(2,249),
(2,250),
(2,251),
(2,252),
(2,253),
(2,254),
(2,255),
(2,256),
(2,257),
(2,258),
(2,259),
(2,260),
(2,261),
(2,262),
(2,263),
(2,264),
(2,265),
(2,266),
(2,267),
(2,268),
(2,269),
(2,270),
(2,271),
(2,272),
(2,273),
(2,274),
(2,275),
(2,276),
(3,1),
(3,2),
(3,3),
(3,4),
(3,5),
(3,6),
(3,7),
(3,8),
(3,9),
(3,10),
(3,11),
(3,12),
(3,13),
(3,14),
(3,15),
(3,16),
(3,17),
(3,18),
(3,19),
(3,20),
(3,21),
(3,22),
(3,23),
(3,24),
(3,25),
(3,26),
(3,27),
(3,28),
(3,29),
(3,30),
(3,31),
(3,32),
(3,33),
(3,34),
(3,35),
(3,36),
(3,37),
(3,38),
(3,39),
(3,40),
(3,41),
(3,42),
(3,43),
(3,44),
(3,45),
(3,46),
(3,47),
(3,48),
(3,49),
(3,50),
(3,51),
(3,52),
(3,53),
(3,54),
(3,55),
(3,56),
(3,57),
(3,58),
(3,59),
(3,60),
(3,61),
(3,62),
(3,63),
(3,64),
(3,65),
(3,66),
(3,67),
(3,68),
(3,69),
(3,70),
(3,71),
(3,72),
(3,73),
(3,74),
(3,75),
(3,76),
(3,77),
(3,78),
(3,79),
(3,80),
(3,81),
(3,82),
(3,83),
(3,84),
(3,85),
(3,86),
(3,87),
(3,88),
(3,89),
(3,90),
(3,91),
(3,92),
(3,93),
(3,94),
(3,95),
(3,96),
(3,97),
(3,98),
(3,99),
(3,100),
(3,101),
(3,102),
(3,103),
(3,104),
(3,105),
(3,106),
(3,107),
(3,108),
(3,109),
(3,110),
(3,111),
(3,112),
(3,113),
(3,114),
(3,115),
(3,116),
(3,117),
(3,118),
(3,119),
(3,120),
(3,121),
(3,122),
(3,123),
(3,124),
(3,125),
(3,126),
(3,127),
(3,128),
(3,129),
(3,130),
(3,131),
(3,132),
(3,133),
(3,134),
(3,135),
(3,136),
(3,137),
(3,138),
(3,139),
(3,140),
(3,141),
(3,142),
(3,143),
(3,144),
(3,145),
(3,146),
(3,147),
(3,148),
(3,149),
(3,150),
(3,151),
(3,152),
(3,153),
(3,154),
(3,155),
(3,156),
(3,157),
(3,158),
(3,159),
(3,160),
(3,161),
(3,162),
(3,163),
(3,164),
(3,165),
(3,166),
(3,167),
(3,168),
(3,169),
(3,170),
(3,171),
(3,172),
(3,173),
(3,174),
(3,175),
(3,176),
(3,177),
(3,178),
(3,179),
(3,180),
(3,181),
(3,182),
(3,183),
(3,184),
(3,185),
(3,186),
(3,187),
(3,188),
(3,189),
(3,190),
(3,191),
(3,192),
(3,193),
(3,194),
(3,195),
(3,196),
(3,197),
(3,198),
(3,199),
(3,200),
(3,201),
(3,202),
(3,203),
(3,204),
(3,205),
(3,206),
(3,207),
(3,208),
(3,209),
(3,210),
(3,211),
(3,212),
(3,213),
(3,214),
(3,215),
(3,216),
(3,217),
(3,218),
(3,219),
(3,220),
(3,221),
(3,222),
(3,223),
(3,224),
(3,225),
(3,226),
(3,227),
(3,228),
(3,229),
(3,230),
(3,231),
(3,232),
(3,233),
(3,234),
(3,235),
(3,236),
(3,237),
(3,238),
(3,239),
(3,240),
(3,241),
(3,242),
(3,243),
(3,244),
(3,245),
(3,246),
(3,247),
(3,248),
(3,249),
(3,250),
(3,251),
(3,252),
(3,253),
(3,254),
(3,255),
(3,256),
(3,257),
(3,258),
(3,259),
(3,260),
(3,261),
(3,262),
(3,263),
(3,264),
(3,265),
(3,266),
(3,267),
(3,268),
(3,269),
(3,270),
(3,271),
(3,272),
(3,273),
(3,274),
(3,275),
(3,276),
(4,1),
(4,2),
(4,3),
(4,4),
(4,5),
(4,6),
(4,7),
(4,8),
(4,9),
(4,10),
(4,11),
(4,12),
(4,13),
(4,14),
(4,15),
(4,16),
(4,17),
(4,18),
(4,19),
(4,20),
(4,21),
(4,22),
(4,23),
(4,24),
(4,25),
(4,26),
(4,27),
(4,28),
(4,29),
(4,30),
(4,31),
(4,32),
(4,33),
(4,34),
(4,35),
(4,36),
(4,37),
(4,38),
(4,39),
(4,40),
(4,41),
(4,42),
(4,43),
(4,44),
(4,45),
(4,46),
(4,47),
(4,48),
(4,49),
(4,50),
(4,51),
(4,52),
(4,53),
(4,54),
(4,55),
(4,56),
(4,57),
(4,58),
(4,59),
(4,60),
(4,61),
(4,62),
(4,63),
(4,64),
(4,65),
(4,66),
(4,67),
(4,68),
(4,69),
(4,70),
(4,71),
(4,72),
(4,73),
(4,74),
(4,75),
(4,76),
(4,77),
(4,78),
(4,79),
(4,80),
(4,81),
(4,82),
(4,83),
(4,84),
(4,85),
(4,86),
(4,87),
(4,88),
(4,89),
(4,90),
(4,91),
(4,92),
(4,93),
(4,94),
(4,95),
(4,96),
(4,97),
(4,98),
(4,99),
(4,100),
(4,101),
(4,102),
(4,103),
(4,104),
(4,105),
(4,106),
(4,107),
(4,108),
(4,109),
(4,110),
(4,111),
(4,112),
(4,113),
(4,114),
(4,115),
(4,116),
(4,117),
(4,118),
(4,119),
(4,120),
(4,121),
(4,122),
(4,123),
(4,124),
(4,125),
(4,126),
(4,127),
(4,128),
(4,129),
(4,130),
(4,131),
(4,132),
(4,133),
(4,134),
(4,135),
(4,136),
(4,137),
(4,138),
(4,139),
(4,140),
(4,141),
(4,142),
(4,143),
(4,144),
(4,145),
(4,146),
(4,147),
(4,148),
(4,149),
(4,150),
(4,151),
(4,152),
(4,153),
(4,154),
(4,155),
(4,156),
(4,157),
(4,158),
(4,159),
(4,160),
(4,161),
(4,162),
(4,163),
(4,164),
(4,165),
(4,166),
(4,167),
(4,168),
(4,169),
(4,170),
(4,171),
(4,172),
(4,173),
(4,174),
(4,175),
(4,176),
(4,177),
(4,178),
(4,179),
(4,180),
(4,181),
(4,182),
(4,183),
(4,184),
(4,185),
(4,186),
(4,187),
(4,188),
(4,189),
(4,190),
(4,191),
(4,192),
(4,193),
(4,194),
(4,195),
(4,196),
(4,197),
(4,198),
(4,199),
(4,200),
(4,201),
(4,202),
(4,203),
(4,204),
(4,205),
(4,206),
(4,207),
(4,208),
(4,209),
(4,210),
(4,211),
(4,212),
(4,213),
(4,214),
(4,215),
(4,216),
(4,217),
(4,218),
(4,219),
(4,220),
(4,221),
(4,222),
(4,223),
(4,224),
(4,225),
(4,226),
(4,227),
(4,228),
(4,229),
(4,230),
(4,231),
(4,232),
(4,233),
(4,234),
(4,235),
(4,236),
(4,237),
(4,238),
(4,239),
(4,240),
(4,241),
(4,242),
(4,243),
(4,244),
(4,245),
(4,246),
(4,247),
(4,248),
(4,249),
(4,250),
(4,251),
(4,252),
(4,253),
(4,254),
(4,255),
(4,256),
(4,257),
(4,258),
(4,259),
(4,260),
(4,261),
(4,262),
(4,263),
(4,264),
(4,265),
(4,266),
(4,267),
(4,268),
(4,269),
(4,270),
(4,271),
(4,272),
(4,273),
(4,274),
(4,275),
(4,276);
/*!40000 ALTER TABLE `permission_role` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `permissions` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `api_path` varchar(255) NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `created_by` varchar(255) DEFAULT NULL,
  `method` varchar(255) NOT NULL,
  `module` varchar(255) NOT NULL,
  `name` varchar(255) NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `updated_by` varchar(255) DEFAULT NULL,
  `version` bigint(20) NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_permission_endpoint` (`api_path`,`method`,`module`)
) ENGINE=InnoDB AUTO_INCREMENT=277 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `permissions` WRITE;
/*!40000 ALTER TABLE `permissions` DISABLE KEYS */;
INSERT INTO `permissions` VALUES
(1,'/api/v1/redis/cache/{key}','2026-01-22 16:17:11.286354','','DELETE','REDISTEST','Delete Cache Value',NULL,NULL,0),
(2,'/api/v1/reviews/{id}','2026-01-22 16:17:11.340235','','GET','REVIEW','Get Review By Id',NULL,NULL,0),
(3,'/api/v1/vouchers','2026-01-22 16:17:11.342231','','PUT','VOUCHER','Update Voucher',NULL,NULL,0),
(4,'/api/v1/addresses/{id}','2026-01-22 16:17:11.345298','','GET','ADDRESS','Get Address By Id',NULL,NULL,0),
(5,'/api/v1/auth/account','2026-01-22 16:17:11.347681','','GET','AUTH','Get Account',NULL,NULL,0),
(6,'/api/v1/order-earnings-summaries','2026-01-22 16:17:11.349934','','POST','ORDEREARNINGSSUMMARY','Create Order Earnings Summary',NULL,NULL,0),
(7,'/api/v1/payment/vnpay/create','2026-01-22 16:17:11.352446','','POST','PAYMENT','Create V N Pay Payment',NULL,NULL,0),
(8,'/api/v1/wallets/{id}/add-balance','2026-01-22 16:17:11.354891','','PUT','WALLET','Add Balance',NULL,NULL,0),
(9,'/api/v1/customer-profiles','2026-01-22 16:17:11.357374','','GET','CUSTOMERPROFILE','Get All Customer Profiles',NULL,NULL,0),
(10,'/api/v1/carts','2026-01-22 16:17:11.360567','','POST','CART','Save Or Update Cart',NULL,NULL,0),
(11,'/api/v1/favorites/customer/{customerId}','2026-01-22 16:17:11.363706','','GET','FAVORITE','Get Favourites By Customer Id',NULL,NULL,0),
(12,'/v3/api-docs/swagger-config','2026-01-22 16:17:11.365890','','GET','SWAGGERCONFIGRESOURCE','Openapi Json',NULL,NULL,0),
(13,'/api/v1/reviews/my-driver','2026-01-22 16:17:11.369090','','GET','REVIEW','Get Reviews For My Driver',NULL,NULL,0),
(14,'/api/v1/menu-options/group/{groupId}','2026-01-22 16:17:11.371578','','GET','MENUOPTION','Get Menu Options By Group Id',NULL,NULL,0),
(15,'/api/v1/dish-categories','2026-01-22 16:17:11.375213','','GET','DISHCATEGORY','Get All Dish Categories',NULL,NULL,0),
(16,'/api/v1/wallet-transactions/wallet/{walletId}','2026-01-22 16:17:11.378677','','GET','WALLETTRANSACTION','Get Wallet Transactions By Wallet Id',NULL,NULL,0),
(17,'/api/v1/wallet-transactions','2026-01-22 16:17:11.381792','','POST','WALLETTRANSACTION','Create Wallet Transaction',NULL,NULL,0),
(18,'/api/v1/monthly-revenue-reports/year/{year}','2026-01-22 16:17:11.383961','','GET','MONTHLYREVENUEREPORT','Get Monthly Revenue Reports By Year',NULL,NULL,0),
(19,'/api/v1/restaurants','2026-01-22 16:17:11.386152','','PUT','RESTAURANT','Update Restaurant',NULL,NULL,0),
(20,'/api/v1/restaurants/{id}','2026-01-22 16:17:11.389075','','GET','RESTAURANT','Get Restaurant By Id',NULL,NULL,0),
(21,'/api/v1/order-items','2026-01-22 16:17:11.391094','','PUT','ORDERITEM','Update Order Item',NULL,NULL,0),
(22,'/api/v1/cart-item-options/{id}','2026-01-22 16:17:11.393106','','DELETE','CARTITEMOPTION','Delete Cart Item Option',NULL,NULL,0),
(23,'/api/v1/permissions','2026-01-22 16:17:11.395107','','GET','PERMISSION','Get All Permissions',NULL,NULL,0),
(24,'/api/v1/favorites','2026-01-22 16:17:11.399107','','POST','FAVORITE','Create Favourite',NULL,NULL,0),
(25,'/api/v1/order-earnings-summaries/date-range','2026-01-22 16:17:11.402110','','GET','ORDEREARNINGSSUMMARY','Get Order Earnings Summaries By Date Range',NULL,NULL,0),
(26,'/api/v1/restaurants/slug/{slug}','2026-01-22 16:17:11.405107','','GET','RESTAURANT','Get Restaurant By Slug',NULL,NULL,0),
(27,'/api/v1/system-configurations','2026-01-22 16:17:11.408105','','GET','SYSTEMCONFIGURATION','Get All System Configurations',NULL,NULL,0),
(28,'/api/v1/driver-profiles','2026-01-22 16:17:11.411106','','POST','DRIVERPROFILE','Create Driver Profile',NULL,NULL,0),
(29,'/api/v1/orders/{id}/driver/picked-up','2026-01-22 16:17:11.414106','','PATCH','ORDER','Mark Order As Picked Up',NULL,NULL,0),
(30,'/api/v1/reviews','2026-01-22 16:17:11.418107','','PUT','REVIEW','Update Review',NULL,NULL,0),
(31,'/api/v1/driver-profiles/go-offline','2026-01-22 16:17:11.421108','','POST','DRIVERPROFILE','Go Offline',NULL,NULL,0),
(32,'/api/v1/restaurant-types','2026-01-22 16:17:11.424109','','POST','RESTAURANTTYPE','Create Restaurant Type',NULL,NULL,0),
(33,'/api/v1/email/verify-otp','2026-01-22 16:17:11.427213','','POST','EMAILVERIFICATION','Verify Email With Otp',NULL,NULL,0),
(34,'/api/v1/wallets/{id}','2026-01-22 16:17:11.430214','','GET','WALLET','Get Wallet By Id',NULL,NULL,0),
(35,'/api/v1/cart-items','2026-01-22 16:17:11.433222','','GET','CARTITEM','Get All Cart Items',NULL,NULL,0),
(36,'/sitemap.xml','2026-01-22 16:17:11.436224','','GET','SITEMAP','Get Sitemap',NULL,NULL,0),
(37,'/api/v1/restaurants/{id}/open','2026-01-22 16:17:11.438654','','POST','RESTAURANT','Open Restaurant',NULL,NULL,0),
(38,'/api/v1/favorites/{id}','2026-01-22 16:17:11.441678','','DELETE','FAVORITE','Delete Favourite',NULL,NULL,0),
(39,'/api/v1/orders/{id}/restaurant/accept','2026-01-22 16:17:11.442704','','PATCH','ORDER','Accept Order',NULL,NULL,0),
(40,'/api/v1/dishes/restaurant/{restaurantId}','2026-01-22 16:17:11.446025','','GET','DISH','Get Dishes By Restaurant Id',NULL,NULL,0),
(41,'/api/v1/carts/restaurant/{restaurantId}','2026-01-22 16:17:11.448032','','GET','CART','Get Carts By Restaurant Id',NULL,NULL,0),
(42,'/api/v1/order-items/{id}','2026-01-22 16:17:11.450254','','DELETE','ORDERITEM','Delete Order Item',NULL,NULL,0),
(43,'/api/v1/dishes/{id}','2026-01-22 16:17:11.452253','','GET','DISH','Get Dish By Id',NULL,NULL,0),
(44,'/api/v1/orders','2026-01-22 16:17:11.455467','','POST','ORDER','Create Order',NULL,NULL,0),
(45,'/api/v1/orders/{id}/customer/cancel','2026-01-22 16:17:11.457817','','PATCH','ORDER','Cancel Order',NULL,NULL,0),
(46,'/api/v1/addresses','2026-01-22 16:17:11.460024','','PUT','ADDRESS','Update Address',NULL,NULL,0),
(47,'/api/v1/auth/logout','2026-01-22 16:17:11.462828','','POST','AUTH','Logout',NULL,NULL,0),
(48,'/api/v1/redis/cache/{key}','2026-01-22 16:17:11.464922','','GET','REDISTEST','Get Cache Value',NULL,NULL,0),
(49,'/api/v1/email/check','2026-01-22 16:17:11.467076','','GET','EMAILVERIFICATION','Check Verification',NULL,NULL,0),
(50,'/api/v1/customer-profiles/user/{userId}','2026-01-22 16:17:11.469189','','GET','CUSTOMERPROFILE','Get Customer Profile By User Id',NULL,NULL,0),
(51,'/api/v1/vouchers','2026-01-22 16:17:11.471191','','POST','VOUCHER','Create Voucher',NULL,NULL,0),
(52,'/api/v1/customer-profiles/{id}','2026-01-22 16:17:11.472810','','DELETE','CUSTOMERPROFILE','Delete Customer Profile',NULL,NULL,0),
(53,'/api/v1/auth/login','2026-01-22 16:17:11.474338','','POST','AUTH','Login',NULL,NULL,0),
(54,'/api/v1/orders/driver/{driverId}/status/{orderStatus}','2026-01-22 16:17:11.476535','','GET','ORDER','Get Orders By Driver Id And Status',NULL,NULL,0),
(55,'/api/v1/users','2026-01-22 16:17:11.478993','','PUT','USER','Update User',NULL,NULL,0),
(56,'/api/v1/permissions/{id}','2026-01-22 16:17:11.481505','','DELETE','PERMISSION','Delete Permission',NULL,NULL,0),
(57,'/api/v1/carts/customer/{customerId}/restaurant/{restaurantId}','2026-01-22 16:17:11.483186','','GET','CART','Get Cart By Customer Id And Restaurant Id',NULL,NULL,0),
(58,'/api/v1/monthly-revenue-reports','2026-01-22 16:17:11.485143','','PUT','MONTHLYREVENUEREPORT','Update Monthly Revenue Report',NULL,NULL,0),
(59,'/api/v1/menu-option-groups','2026-01-22 16:17:11.486216','','GET','MENUOPTIONGROUP','Get All Menu Option Groups',NULL,NULL,0),
(60,'/api/v1/wallet-transactions/payment','2026-01-22 16:17:11.488222','','POST','WALLETTRANSACTION','Payment For Order',NULL,NULL,0),
(61,'/api/v1/dishes','2026-01-22 16:17:11.490474','','POST','DISH','Create Dish',NULL,NULL,0),
(62,'/api/v1/restaurants/nearby','2026-01-22 16:17:11.492655','','GET','RESTAURANT','Get Nearby Restaurants',NULL,NULL,0),
(63,'/api/v1/wallets/user/{userId}','2026-01-22 16:17:11.495066','','GET','WALLET','Get Wallet By User Id',NULL,NULL,0),
(64,'/api/v1/users/{id}','2026-01-22 16:17:11.497250','','DELETE','USER','Delete User',NULL,NULL,0),
(65,'/api/v1/payment/cod/process','2026-01-22 16:17:11.500317','','POST','PAYMENT','Process C O D Payment',NULL,NULL,0),
(66,'/api/v1/reviews/order/{orderId}','2026-01-22 16:17:11.501446','','GET','REVIEW','Get Reviews By Order Id',NULL,NULL,0),
(67,'/api/v1/orders/driver/{driverId}','2026-01-22 16:17:11.503511','','GET','ORDER','Get Orders By Driver Id',NULL,NULL,0),
(68,'/api/v1/restaurants','2026-01-22 16:17:11.506191','','POST','RESTAURANT','Create Restaurant',NULL,NULL,0),
(69,'/api/v1/wallets','2026-01-22 16:17:11.508245','','GET','WALLET','Get All Wallets',NULL,NULL,0),
(70,'/api/v1/cart-item-options/{id}','2026-01-22 16:17:11.510389','','GET','CARTITEMOPTION','Get Cart Item Option By Id',NULL,NULL,0),
(71,'/api/v1/order-items','2026-01-22 16:17:11.512384','','POST','ORDERITEM','Create Order Item',NULL,NULL,0),
(72,'/api/v1/menu-option-groups/{id}','2026-01-22 16:17:11.513545','','DELETE','MENUOPTIONGROUP','Delete Menu Option Group',NULL,NULL,0),
(73,'/api/v1/payment/commission/{orderId}','2026-01-22 16:17:11.515554','','GET','PAYMENT','Calculate Commissions',NULL,NULL,0),
(74,'/api/v1/orders/status/{orderStatus}','2026-01-22 16:17:11.518559','','GET','ORDER','Get Orders By Status',NULL,NULL,0),
(75,'/api/v1/wallets/{id}/subtract-balance','2026-01-22 16:17:11.520557','','PUT','WALLET','Subtract Balance',NULL,NULL,0),
(76,'/api/v1/customer-profiles','2026-01-22 16:17:11.521659','','PUT','CUSTOMERPROFILE','Update Customer Profile',NULL,NULL,0),
(77,'/api/v1/system-configurations/{id}','2026-01-22 16:17:11.523760','','DELETE','SYSTEMCONFIGURATION','Delete System Configuration',NULL,NULL,0),
(78,'/api/v1/email/resend','2026-01-22 16:17:11.526260','','POST','EMAILVERIFICATION','Resend Verification',NULL,NULL,0),
(79,'/api/v1/roles','2026-01-22 16:17:11.528142','','GET','ROLE','Get All Roles',NULL,NULL,0),
(80,'/api/v1/dish-categories','2026-01-22 16:17:11.529403','','PUT','DISHCATEGORY','Update Dish Category',NULL,NULL,0),
(81,'/api/v1/orders/customer/{customerId}','2026-01-22 16:17:11.531394','','GET','ORDER','Get Orders By Customer Id',NULL,NULL,0),
(82,'/api/v1/favorites/{id}','2026-01-22 16:17:11.533191','','GET','FAVORITE','Get Favourite By Id',NULL,NULL,0),
(83,'/api/v1/order-items/{id}','2026-01-22 16:17:11.535073','','GET','ORDERITEM','Get Order Item By Id',NULL,NULL,0),
(84,'/v3/api-docs','2026-01-22 16:17:11.536184','','GET','OPENAPIWEBMVCRESOURCE','Openapi Json',NULL,NULL,0),
(85,'/api/v1/permissions','2026-01-22 16:17:11.538462','','PUT','PERMISSION','Update Permission',NULL,NULL,0),
(86,'/api/v1/addresses','2026-01-22 16:17:11.539687','','POST','ADDRESS','Create Address',NULL,NULL,0),
(87,'/api/v1/redis/cache','2026-01-22 16:17:11.543048','','POST','REDISTEST','Set Cache Value',NULL,NULL,0),
(88,'/api/v1/orders/restaurant/{restaurantId}','2026-01-22 16:17:11.544539','','GET','ORDER','Get Orders By Restaurant Id',NULL,NULL,0),
(89,'/api/v1/payment/vnpay/wallet-callback','2026-01-22 16:17:11.547000','','GET','PAYMENT','Vnpay Wallet Callback',NULL,NULL,0),
(90,'/api/v1/orders/customer/{customerId}/status/{orderStatus}','2026-01-22 16:17:11.548014','','GET','ORDER','Get Orders By Customer Id And Status',NULL,NULL,0),
(91,'/api/v1/system-configurations','2026-01-22 16:17:11.549378','','PUT','SYSTEMCONFIGURATION','Update System Configuration',NULL,NULL,0),
(92,'/api/v1/menu-options','2026-01-22 16:17:11.551378','','GET','MENUOPTION','Get All Menu Options',NULL,NULL,0),
(93,'/api/v1/orders/my-restaurant','2026-01-22 16:17:11.553341','','GET','ORDER','Get Orders By Current Owner Restaurant',NULL,NULL,0),
(94,'/api/v1/monthly-revenue-reports/{id}','2026-01-22 16:17:11.554353','','DELETE','MONTHLYREVENUEREPORT','Delete Monthly Revenue Report',NULL,NULL,0),
(95,'/api/v1/vouchers/restaurant/{restaurantId}','2026-01-22 16:17:11.557217','','GET','VOUCHER','Get Vouchers By Restaurant Id',NULL,NULL,0),
(96,'/api/v1/order-item-options','2026-01-22 16:17:11.559441','','GET','ORDERITEMOPTION','Get All Order Item Options',NULL,NULL,0),
(97,'/api/v1/carts/my-carts','2026-01-22 16:17:11.562624','','GET','CART','Get My Cart',NULL,NULL,0),
(98,'/api/v1/customer-profiles/{id}','2026-01-22 16:17:11.564072','','GET','CUSTOMERPROFILE','Get Customer Profile By Id',NULL,NULL,0),
(99,'/api/v1/payment/cod/validate','2026-01-22 16:17:11.567100','','POST','PAYMENT','Validate C O D Payment',NULL,NULL,0),
(100,'/api/v1/restaurant-types','2026-01-22 16:17:11.569129','','PUT','RESTAURANTTYPE','Update Restaurant Type',NULL,NULL,0),
(101,'/api/v1/cart-items','2026-01-22 16:17:11.571323','','PUT','CARTITEM','Update Cart Item',NULL,NULL,0),
(102,'/api/v1/users','2026-01-22 16:17:11.573418','','POST','USER','Create New User',NULL,NULL,0),
(103,'/api/v1/order-earnings-summaries/platform/total','2026-01-22 16:17:11.575422','','GET','ORDEREARNINGSSUMMARY','Get Total Platform Earnings',NULL,NULL,0),
(104,'/api/v1/payment/vnpay/wallet/create','2026-01-22 16:17:11.577102','','POST','PAYMENT','Create V N Pay Wallet Top Up',NULL,NULL,0),
(105,'/api/v1/monthly-revenue-reports/generate','2026-01-22 16:17:11.578561','','POST','MONTHLYREVENUEREPORT','Generate Monthly Revenue Report',NULL,NULL,0),
(106,'/api/v1/monthly-revenue-reports','2026-01-22 16:17:11.580478','','POST','MONTHLYREVENUEREPORT','Create Monthly Revenue Report',NULL,NULL,0),
(107,'/api/v1/monthly-revenue-reports/restaurant/{restaurantId}/month-year','2026-01-22 16:17:11.581486','','GET','MONTHLYREVENUEREPORT','Get Monthly Revenue Report By Restaurant And Month Year',NULL,NULL,0),
(108,'/api/v1/dish-categories/{id}','2026-01-22 16:17:11.583494','','DELETE','DISHCATEGORY','Delete Dish Category',NULL,NULL,0),
(109,'/api/v1/wallet-transactions/{id}','2026-01-22 16:17:11.585480','','DELETE','WALLETTRANSACTION','Delete Wallet Transaction',NULL,NULL,0),
(110,'/v3/api-docs.yaml','2026-01-22 16:17:11.587825','','GET','OPENAPIWEBMVCRESOURCE','Openapi Yaml',NULL,NULL,0),
(111,'/api/v1/order-items/order/{orderId}','2026-01-22 16:17:11.589334','','GET','ORDERITEM','Get Order Items By Order Id',NULL,NULL,0),
(112,'/api/v1/users/{id}','2026-01-22 16:17:11.590645','','GET','USER','Get User By Id',NULL,NULL,0),
(113,'/api/v1/orders/{id}/driver/delivered','2026-01-22 16:17:11.592813','','PATCH','ORDER','Mark Order As Delivered',NULL,NULL,0),
(114,'/api/v1/cart-item-options','2026-01-22 16:17:11.595049','','GET','CARTITEMOPTION','Get All Cart Item Options',NULL,NULL,0),
(115,'/api/v1/cart-items/{id}','2026-01-22 16:17:11.596100','','DELETE','CARTITEM','Delete Cart Item',NULL,NULL,0),
(116,'/api/v1/menu-option-groups/{id}','2026-01-22 16:17:11.598529','','GET','MENUOPTIONGROUP','Get Menu Option Group By Id',NULL,NULL,0),
(117,'/api/v1/orders/{id}/driver/reject','2026-01-22 16:17:11.600742','','PATCH','ORDER','Reject Order By Driver',NULL,NULL,0),
(118,'/api/v1/carts/{id}','2026-01-22 16:17:11.602752','','GET','CART','Get Cart By Id',NULL,NULL,0),
(119,'/api/v1/customer-profiles','2026-01-22 16:17:11.604191','','POST','CUSTOMERPROFILE','Create Customer Profile',NULL,NULL,0),
(120,'/api/v1/menu-option-groups','2026-01-22 16:17:11.606189','','PUT','MENUOPTIONGROUP','Update Menu Option Group',NULL,NULL,0),
(121,'/api/v1/order-item-options/order-item/{orderItemId}','2026-01-22 16:17:11.608194','','GET','ORDERITEMOPTION','Get Order Item Options By Order Item Id',NULL,NULL,0),
(122,'/api/v1/cart-items/cart/{cartId}','2026-01-22 16:17:11.610350','','GET','CARTITEM','Get Cart Items By Cart Id',NULL,NULL,0),
(123,'/api/v1/orders/{id}','2026-01-22 16:17:11.611366','','DELETE','ORDER','Delete Order',NULL,NULL,0),
(124,'/api/v1/order-earnings-summaries/driver/{driverId}','2026-01-22 16:17:11.613364','','GET','ORDEREARNINGSSUMMARY','Get Order Earnings Summaries By Driver Id',NULL,NULL,0),
(125,'/api/v1/system-configurations/{id}','2026-01-22 16:17:11.615402','','GET','SYSTEMCONFIGURATION','Get System Configuration By Id',NULL,NULL,0),
(126,'/api/v1/dishes','2026-01-22 16:17:11.617404','','PUT','DISH','Update Dish',NULL,NULL,0),
(127,'/api/v1/addresses/customer/{customerId}','2026-01-22 16:17:11.620700','','GET','ADDRESS','Get Addresses By Customer Id',NULL,NULL,0),
(128,'/api/v1/dish-categories','2026-01-22 16:17:11.622694','','POST','DISHCATEGORY','Create Dish Category',NULL,NULL,0),
(129,'/api/v1/wallets','2026-01-22 16:17:11.625702','','PUT','WALLET','Update Wallet',NULL,NULL,0),
(130,'/api/v1/restaurants/{id}/menu','2026-01-22 16:17:11.627704','','GET','RESTAURANT','Get Restaurant Menu',NULL,NULL,0),
(131,'/api/v1/order-earnings-summaries/order/{orderId}','2026-01-22 16:17:11.629701','','GET','ORDEREARNINGSSUMMARY','Get Order Earnings Summary By Order Id',NULL,NULL,0),
(132,'/api/v1/dishes/category/{categoryId}','2026-01-22 16:17:11.630720','','GET','DISH','Get Dishes By Category Id',NULL,NULL,0),
(133,'/api/v1/order-earnings-summaries','2026-01-22 16:17:11.633154','','GET','ORDEREARNINGSSUMMARY','Get All Order Earnings Summaries',NULL,NULL,0),
(134,'/api/v1/order-item-options/{id}','2026-01-22 16:17:11.635303','','DELETE','ORDERITEMOPTION','Delete Order Item Option',NULL,NULL,0),
(135,'/api/v1/permissions','2026-01-22 16:17:11.637686','','POST','PERMISSION','Create Permission',NULL,NULL,0),
(136,'/api/v1/chat/order/{orderId}/count','2026-01-22 16:17:11.638740','','GET','CHATREST','Get Message Count',NULL,NULL,0),
(137,'/api/v1/restaurants/{id}/close','2026-01-22 16:17:11.640757','','POST','RESTAURANT','Close Restaurant',NULL,NULL,0),
(138,'/api/v1/order-earnings-summaries/{id}','2026-01-22 16:17:11.642774','','GET','ORDEREARNINGSSUMMARY','Get Order Earnings Summary By Id',NULL,NULL,0),
(139,'/api/v1/vouchers/code/{code}','2026-01-22 16:17:11.644780','','GET','VOUCHER','Get Voucher By Code',NULL,NULL,0),
(140,'/api/v1/system-configurations','2026-01-22 16:17:11.645772','','POST','SYSTEMCONFIGURATION','Create System Configuration',NULL,NULL,0),
(141,'/api/v1/carts','2026-01-22 16:17:11.648040','','GET','CART','Get All Carts',NULL,NULL,0),
(142,'/api/v1/payment/cod/available','2026-01-22 16:17:11.650424','','GET','PAYMENT','Check C O D Availability',NULL,NULL,0),
(143,'/api/v1/monthly-revenue-reports/{id}','2026-01-22 16:17:11.652428','','GET','MONTHLYREVENUEREPORT','Get Monthly Revenue Report By Id',NULL,NULL,0),
(144,'/api/v1/roles','2026-01-22 16:17:11.653425','','PUT','ROLE','Update Role',NULL,NULL,0),
(145,'/api/v1/auth/register','2026-01-22 16:17:11.654427','','POST','AUTH','Create New User',NULL,NULL,0),
(146,'/api/v1/cart-items','2026-01-22 16:17:11.656426','','POST','CARTITEM','Create Cart Item',NULL,NULL,0),
(147,'/api/v1/driver-profiles/user/{userId}','2026-01-22 16:17:11.657464','','GET','DRIVERPROFILE','Get Driver Profile By User Id',NULL,NULL,0),
(148,'/api/v1/wallet-transactions','2026-01-22 16:17:11.661543','','GET','WALLETTRANSACTION','Get All Wallet Transactions',NULL,NULL,0),
(149,'/api/v1/dish-categories/{id}','2026-01-22 16:17:11.663547','','GET','DISHCATEGORY','Get Dish Category By Id',NULL,NULL,0),
(150,'/api/v1/roles/{id}','2026-01-22 16:17:11.668658','','DELETE','ROLE','Delete Role',NULL,NULL,0),
(151,'/api/v1/wallet-transactions/{id}','2026-01-22 16:17:11.671413','','GET','WALLETTRANSACTION','Get Wallet Transaction By Id',NULL,NULL,0),
(152,'/api/v1/orders/{id}/driver/arrived','2026-01-22 16:17:11.673636','','PATCH','ORDER','Mark Order As Arrived',NULL,NULL,0),
(153,'/api/v1/menu-options','2026-01-22 16:17:11.675651','','PUT','MENUOPTION','Update Menu Option',NULL,NULL,0),
(154,'/api/v1/favorites','2026-01-22 16:17:11.677650','','GET','FAVORITE','Get All Favourites',NULL,NULL,0),
(155,'/api/v1/payment/wallet','2026-01-22 16:17:11.679672','','POST','PAYMENT','Process Wallet Payment',NULL,NULL,0),
(156,'/api/v1/menu-options/{id}','2026-01-22 16:17:11.682020','','DELETE','MENUOPTION','Delete Menu Option',NULL,NULL,0),
(157,'/api/v1/order-item-options','2026-01-22 16:17:11.685061','','PUT','ORDERITEMOPTION','Update Order Item Option',NULL,NULL,0),
(158,'/api/v1/driver-profiles','2026-01-22 16:17:11.687373','','GET','DRIVERPROFILE','Get All Driver Profiles',NULL,NULL,0),
(159,'/api/v1/driver-profiles/{id}','2026-01-22 16:17:11.689372','','DELETE','DRIVERPROFILE','Delete Driver Profile',NULL,NULL,0),
(160,'/api/v1/order-earnings-summaries/generate/{orderId}','2026-01-22 16:17:11.691869','','POST','ORDEREARNINGSSUMMARY','Generate Order Earnings Summary',NULL,NULL,0),
(161,'/api/v1/cart-items/{id}','2026-01-22 16:17:11.693867','','GET','CARTITEM','Get Cart Item By Id',NULL,NULL,0),
(162,'/api/v1/wallet-transactions/refund','2026-01-22 16:17:11.697039','','POST','WALLETTRANSACTION','Refund For Order',NULL,NULL,0),
(163,'/api/v1/restaurant-types','2026-01-22 16:17:11.699040','','GET','RESTAURANTTYPE','Get All Restaurant Types',NULL,NULL,0),
(164,'/api/v1/menu-option-groups','2026-01-22 16:17:11.701458','','POST','MENUOPTIONGROUP','Create Menu Option Group',NULL,NULL,0),
(165,'/api/v1/payment/vnpay/callback','2026-01-22 16:17:11.703489','','GET','PAYMENT','Vnpay Callback',NULL,NULL,0),
(166,'/api/v1/wallet-transactions/withdraw','2026-01-22 16:17:11.705595','','POST','WALLETTRANSACTION','Withdraw From Wallet',NULL,NULL,0),
(167,'/api/v1/orders/{id}','2026-01-22 16:17:11.707599','','GET','ORDER','Get Order By Id',NULL,NULL,0),
(168,'/api/v1/orders/{id}/driver/accept','2026-01-22 16:17:11.710593','','PATCH','ORDER','Accept Order By Driver',NULL,NULL,0),
(169,'/api/v1/orders','2026-01-22 16:17:11.712812','','GET','ORDER','Get All Orders',NULL,NULL,0),
(170,'/api/v1/files','2026-01-22 16:17:11.714809','','POST','FILE','Upload File',NULL,NULL,0),
(171,'/api/v1/order-earnings-summaries/restaurant/{restaurantId}','2026-01-22 16:17:11.716814','','GET','ORDEREARNINGSSUMMARY','Get Order Earnings Summaries By Restaurant Id',NULL,NULL,0),
(172,'/api/v1/vouchers','2026-01-22 16:17:11.718811','','GET','VOUCHER','Get All Vouchers',NULL,NULL,0),
(173,'/api/v1/cart-item-options','2026-01-22 16:17:11.721164','','PUT','CARTITEMOPTION','Update Cart Item Option',NULL,NULL,0),
(174,'/api/v1/reviews/target','2026-01-22 16:17:11.723164','','GET','REVIEW','Get Reviews By Target',NULL,NULL,0),
(175,'/api/v1/order-item-options/{id}','2026-01-22 16:17:11.725182','','GET','ORDERITEMOPTION','Get Order Item Option By Id',NULL,NULL,0),
(176,'/api/v1/vouchers/{id}','2026-01-22 16:17:11.727856','','DELETE','VOUCHER','Delete Voucher',NULL,NULL,0),
(177,'/api/v1/order-earnings-summaries/driver/{driverId}/total','2026-01-22 16:17:11.729871','','GET','ORDEREARNINGSSUMMARY','Get Total Driver Earnings',NULL,NULL,0),
(178,'/api/v1/reviews/customer/{customerId}','2026-01-22 16:17:11.732869','','GET','REVIEW','Get Reviews By Customer Id',NULL,NULL,0),
(179,'/api/v1/restaurant-types/{id}','2026-01-22 16:17:11.734870','','DELETE','RESTAURANTTYPE','Delete Restaurant Type',NULL,NULL,0),
(180,'/swagger-ui.html','2026-01-22 16:17:11.737228','','GET','SWAGGERWELCOMEWEBMVC','Redirect To Ui',NULL,NULL,0),
(181,'/api/v1/menu-option-groups/dish/{dishId}','2026-01-22 16:17:11.739537','','GET','MENUOPTIONGROUP','Get Menu Option Groups By Dish Id',NULL,NULL,0),
(182,'/api/v1/cart-item-options/cart-item/{cartItemId}','2026-01-22 16:17:11.742540','','GET','CARTITEMOPTION','Get Cart Item Options By Cart Item Id',NULL,NULL,0),
(183,'/api/v1/reviews/my-restaurant','2026-01-22 16:17:11.744536','','GET','REVIEW','Get Reviews For My Restaurant',NULL,NULL,0),
(184,'/api/v1/dishes','2026-01-22 16:17:11.747614','','GET','DISH','Get All Dishes',NULL,NULL,0),
(185,'/api/v1/roles','2026-01-22 16:17:11.749616','','POST','ROLE','Create Role',NULL,NULL,0),
(186,'/api/v1/monthly-revenue-reports/restaurant/{restaurantId}/year/{year}/total','2026-01-22 16:17:11.751612','','GET','MONTHLYREVENUEREPORT','Get Total Revenue By Restaurant And Year',NULL,NULL,0),
(187,'/api/v1/cart-items/dish/{dishId}','2026-01-22 16:17:11.754686','','GET','CARTITEM','Get Cart Items By Dish Id',NULL,NULL,0),
(188,'/api/v1/redis/info','2026-01-22 16:17:11.757030','','GET','REDISTEST','Get Info',NULL,NULL,0),
(189,'/api/v1/auth/refresh','2026-01-22 16:17:11.760157','','GET','AUTH','Get Refresh Token',NULL,NULL,0),
(190,'/api/v1/reviews/{id}','2026-01-22 16:17:11.761534','','DELETE','REVIEW','Delete Review',NULL,NULL,0),
(191,'/api/v1/addresses/{id}','2026-01-22 16:17:11.764704','','DELETE','ADDRESS','Delete Address',NULL,NULL,0),
(192,'/api/v1/wallet-transactions/my-transactions','2026-01-22 16:17:11.766708','','GET','WALLETTRANSACTION','Get My Wallet Transactions',NULL,NULL,0),
(193,'/api/v1/order-earnings-summaries','2026-01-22 16:17:11.769700','','PUT','ORDEREARNINGSSUMMARY','Update Order Earnings Summary',NULL,NULL,0),
(194,'/api/v1/restaurants','2026-01-22 16:17:11.771704','','GET','RESTAURANT','Get All Restaurants',NULL,NULL,0),
(195,'/api/v1/vouchers/available/order/{orderId}','2026-01-22 16:17:11.773068','','GET','VOUCHER','Get Available Vouchers For Order',NULL,NULL,0),
(196,'/api/v1/roles/{id}','2026-01-22 16:17:11.775616','','GET','ROLE','Get Role By Id',NULL,NULL,0),
(197,'/api/v1/order-items','2026-01-22 16:17:11.776997','','GET','ORDERITEM','Get All Order Items',NULL,NULL,0),
(198,'/api/v1/system-configurations/key/{configKey}','2026-01-22 16:17:11.779387','','GET','SYSTEMCONFIGURATION','Get System Configuration By Key',NULL,NULL,0),
(199,'/api/v1/orders/restaurant/{restaurantId}/status/{orderStatus}','2026-01-22 16:17:11.781402','','GET','ORDER','Get Orders By Restaurant Id And Status',NULL,NULL,0),
(200,'/api/v1/carts/{id}','2026-01-22 16:17:11.783413','','DELETE','CART','Delete Cart',NULL,NULL,0),
(201,'/api/v1/menu-options','2026-01-22 16:17:11.785902','','POST','MENUOPTION','Create Menu Option',NULL,NULL,0),
(202,'/api/v1/carts','2026-01-22 16:17:11.787906','','PUT','CART','Update Cart',NULL,NULL,0),
(203,'/api/v1/carts/customer/{customerId}','2026-01-22 16:17:11.790596','','GET','CART','Get Carts By Customer Id',NULL,NULL,0),
(204,'/api/v1/reviews','2026-01-22 16:17:11.792932','','POST','REVIEW','Create Review',NULL,NULL,0),
(205,'/api/v1/wallet-transactions/deposit','2026-01-22 16:17:11.796042','','POST','WALLETTRANSACTION','Deposit To Wallet',NULL,NULL,0),
(206,'/api/v1/menu-options/{id}','2026-01-22 16:17:11.798055','','GET','MENUOPTION','Get Menu Option By Id',NULL,NULL,0),
(207,'/api/v1/monthly-revenue-reports/restaurant/{restaurantId}','2026-01-22 16:17:11.800058','','GET','MONTHLYREVENUEREPORT','Get Monthly Revenue Reports By Restaurant Id',NULL,NULL,0),
(208,'/api/v1/order-item-options','2026-01-22 16:17:11.802441','','POST','ORDERITEMOPTION','Create Order Item Option',NULL,NULL,0),
(209,'/api/v1/reviews','2026-01-22 16:17:11.805383','','GET','REVIEW','Get All Reviews',NULL,NULL,0),
(210,'/api/v1/order-earnings-summaries/restaurant/{restaurantId}/total','2026-01-22 16:17:11.807393','','GET','ORDEREARNINGSSUMMARY','Get Total Restaurant Earnings',NULL,NULL,0),
(211,'/api/v1/driver-profiles/{id}','2026-01-22 16:17:11.810411','','GET','DRIVERPROFILE','Get Driver Profile By Id',NULL,NULL,0),
(212,'/api/v1/orders/my-driver','2026-01-22 16:17:11.812413','','GET','ORDER','Get Orders By Current Driver',NULL,NULL,0),
(213,'/','2026-01-22 16:17:11.814409','','GET','HELLO','Get Hello World',NULL,NULL,0),
(214,'/robots.txt','2026-01-22 16:17:11.817886','','GET','ROBOTS','Get Robots Txt',NULL,NULL,0),
(215,'/api/v1/redis/driver/location/{driverId}','2026-01-22 16:17:11.820402','','GET','REDISTEST','Get Driver Location',NULL,NULL,0),
(216,'/api/v1/restaurants/my-restaurant/menu','2026-01-22 16:17:11.823033','','GET','RESTAURANT','Get My Restaurant Menu',NULL,NULL,0),
(217,'/api/v1/wallet-transactions','2026-01-22 16:17:11.825561','','PUT','WALLETTRANSACTION','Update Wallet Transaction',NULL,NULL,0),
(218,'/api/v1/orders/{id}/restaurant/ready','2026-01-22 16:17:11.829600','','PATCH','ORDER','Mark Order As Ready',NULL,NULL,0),
(219,'/api/v1/restaurants/{id}','2026-01-22 16:17:11.831627','','DELETE','RESTAURANT','Delete Restaurant',NULL,NULL,0),
(220,'/api/v1/addresses','2026-01-22 16:17:11.834631','','GET','ADDRESS','Get All Addresses',NULL,NULL,0),
(221,'/api/v1/favorites','2026-01-22 16:17:11.837902','','PUT','FAVORITE','Update Favourite',NULL,NULL,0),
(222,'/api/v1/order-earnings-summaries/{id}','2026-01-22 16:17:11.845656','','DELETE','ORDEREARNINGSSUMMARY','Delete Order Earnings Summary',NULL,NULL,0),
(223,'/api/v1/redis/driver/location','2026-01-22 16:17:11.848656','','POST','REDISTEST','Update Driver Location',NULL,NULL,0),
(224,'/api/v1/monthly-revenue-reports/{id}/regenerate','2026-01-22 16:17:11.851829','','POST','MONTHLYREVENUEREPORT','Regenerate Monthly Revenue Report',NULL,NULL,0),
(225,'/api/v1/monthly-revenue-reports/month-year','2026-01-22 16:17:11.854098','','GET','MONTHLYREVENUEREPORT','Get Monthly Revenue Reports By Month And Year',NULL,NULL,0),
(226,'/api/v1/driver-profiles/go-online','2026-01-22 16:17:11.856675','','POST','DRIVERPROFILE','Go Online',NULL,NULL,0),
(227,'/api/v1/order-items/dish/{dishId}','2026-01-22 16:17:11.859062','','GET','ORDERITEM','Get Order Items By Dish Id',NULL,NULL,0),
(228,'/api/v1/driver-profiles','2026-01-22 16:17:11.861170','','PUT','DRIVERPROFILE','Update Driver Profile',NULL,NULL,0),
(229,'/api/v1/cart-item-options','2026-01-22 16:17:11.863171','','POST','CARTITEMOPTION','Create Cart Item Option',NULL,NULL,0),
(230,'/api/v1/vouchers/{id}','2026-01-22 16:17:11.865689','','GET','VOUCHER','Get Voucher By Id',NULL,NULL,0),
(231,'/api/v1/dish-categories/restaurant/{restaurantId}','2026-01-22 16:17:11.867947','','GET','DISHCATEGORY','Get Dish Categories By Restaurant Id',NULL,NULL,0),
(232,'/api/v1/users','2026-01-22 16:17:11.870150','','GET','USER','Get All Users',NULL,NULL,0),
(233,'/api/v1/orders','2026-01-22 16:17:11.873456','','PUT','ORDER','Update Order',NULL,NULL,0),
(234,'/api/v1/orders/{id}/assign-driver','2026-01-22 16:17:11.875829','','PATCH','ORDER','Assign Driver',NULL,NULL,0),
(235,'/api/v1/orders/my-restaurant/status/{orderStatus}','2026-01-22 16:17:11.877832','','GET','ORDER','Get Orders By Current Owner Restaurant And Status',NULL,NULL,0),
(236,'/api/v1/monthly-revenue-reports','2026-01-22 16:17:11.881502','','GET','MONTHLYREVENUEREPORT','Get All Monthly Revenue Reports',NULL,NULL,0),
(237,'/api/v1/wallet-transactions/order/{orderId}','2026-01-22 16:17:11.885118','','GET','WALLETTRANSACTION','Get Wallet Transactions By Order Id',NULL,NULL,0),
(238,'/api/v1/dishes/{id}','2026-01-22 16:17:11.888112','','DELETE','DISH','Delete Dish',NULL,NULL,0),
(239,'/api/v1/chat/order/{orderId}','2026-01-22 16:17:11.890819','','GET','CHATREST','Get Order Chat History',NULL,NULL,0),
(240,'/api/v1/orders/{id}/restaurant/reject','2026-01-23 02:20:21.464035','','PATCH','ORDER','Reject Order By Restaurant',NULL,NULL,0),
(241,'/api/v1/favorites/my-favorites','2026-01-23 11:27:51.387946','','GET','FAVORITE','Get My Favorites',NULL,NULL,0),
(242,'/api/v1/orders/delivery-fee','2026-01-23 11:27:51.467288','','POST','ORDER','Calculate Delivery Fee',NULL,NULL,0),
(243,'/api/v1/orders/my-customer','2026-01-23 11:27:51.471807','','GET','ORDER','Get My Customer Orders',NULL,NULL,0),
(244,'/api/v1/restaurants/{restaurantId}/reports/reviews','2026-01-23 13:45:35.800419','','GET','RESTAURANTREPORT','Get Review Summary',NULL,NULL,0),
(245,'/api/v1/restaurants/{restaurantId}/reports/full','2026-01-23 13:45:35.836860','','GET','RESTAURANTREPORT','Get Full Report',NULL,NULL,0),
(246,'/api/v1/restaurants/{restaurantId}/reports/orders','2026-01-23 13:45:35.838940','','GET','RESTAURANTREPORT','Get Orders Report',NULL,NULL,0),
(247,'/api/v1/restaurants/{restaurantId}/reports/menu','2026-01-23 13:45:35.844125','','GET','RESTAURANTREPORT','Get Menu Analytics',NULL,NULL,0),
(248,'/api/v1/restaurants/{restaurantId}/reports/revenue','2026-01-23 13:45:35.848703','','GET','RESTAURANTREPORT','Get Revenue Report',NULL,NULL,0),
(249,'/api/v1/restaurants/reports/orders','2026-01-23 14:28:08.181403','','GET','RESTAURANTREPORT','Get Orders Report',NULL,NULL,0),
(250,'/api/v1/restaurants/reports/menu','2026-01-23 14:28:08.237025','','GET','RESTAURANTREPORT','Get Menu Analytics',NULL,NULL,0),
(251,'/api/v1/restaurants/reports/revenue','2026-01-23 14:28:08.242848','','GET','RESTAURANTREPORT','Get Revenue Report',NULL,NULL,0),
(252,'/api/v1/restaurants/reports/reviews','2026-01-23 14:28:08.248661','','GET','RESTAURANTREPORT','Get Review Summary',NULL,NULL,0),
(253,'/api/v1/restaurants/reports/full','2026-01-23 14:28:08.253710','','GET','RESTAURANTREPORT','Get Full Report',NULL,NULL,0),
(254,'/api/v1/vouchers/{id}/toggle','2026-01-23 14:28:08.258220','','PUT','VOUCHER','Toggle Voucher Active',NULL,NULL,0),
(255,'/api/v1/restaurants/close','2026-01-23 17:17:56.134304','','POST','RESTAURANT','Close Restaurant',NULL,NULL,0),
(256,'/api/v1/wallets/my-wallet','2026-01-23 17:17:56.169530','','GET','WALLET','Get My Wallet',NULL,NULL,0),
(257,'/api/v1/restaurants/open','2026-01-23 17:17:56.173082','','POST','RESTAURANT','Open Restaurant',NULL,NULL,0),
(258,'/api/v1/restaurants/my-restaurant/status','2026-01-23 18:18:43.173202','','GET','RESTAURANT','Get My Restaurant Status',NULL,NULL,0),
(259,'/api/v1/driver-profiles/my-profile/status','2026-01-23 18:18:43.208483','','GET','DRIVERPROFILE','Get My Profile Status',NULL,NULL,0),
(260,'/api/v1/payment/withdraw','2026-01-24 00:09:22.569154','','POST','PAYMENT','Withdraw',NULL,NULL,0),
(261,'/api/v1/users/{id}/active','2026-01-28 08:35:31.219377','','PUT','USER','Set User Active Status',NULL,NULL,0),
(262,'/api/v1/vouchers/all-restaurants','2026-02-01 09:38:55.273927','','PUT','VOUCHER','Update Voucher For All Restaurants',NULL,NULL,0),
(263,'/api/v1/restaurants/my-restaurant','2026-02-13 05:55:25.406769','','PUT','RESTAURANT','Update My Restaurant',NULL,NULL,0),
(264,'/api/v1/vouchers/all-restaurants','2026-02-13 05:55:25.440444','','POST','VOUCHER','Create Voucher For All Restaurants',NULL,NULL,0),
(265,'/api/v1/restaurants/my-restaurant','2026-02-13 05:55:25.443076','','GET','RESTAURANT','Get My Restaurant',NULL,NULL,0),
(266,'/api/v1/redis/driver/cleanup','2026-02-16 03:52:58.838132','','POST','REDISTEST','Cleanup Invalid Drivers',NULL,NULL,0),
(267,'/api/v1/customer-profile/me','2026-03-16 10:05:25.047490','','DELETE','CUSTOMERPROFILE','Delete Current User Profile',NULL,NULL,0),
(268,'/api/v1/reviews/restaurant/{restaurantId}','2026-03-16 10:05:25.082814','','GET','REVIEW','Get Reviews By Restaurant Id',NULL,NULL,0),
(269,'/api/v1/customer-profile/me','2026-03-16 10:05:25.087960','','GET','CUSTOMERPROFILE','Get Current User Profile',NULL,NULL,0),
(270,'/api/v1/addresses/me/{id}','2026-03-16 10:05:25.088466','','PUT','ADDRESS','Update Current User Address',NULL,NULL,0),
(271,'/api/v1/addresses/me','2026-03-16 10:05:25.088466','','GET','ADDRESS','Get Current User Addresses',NULL,NULL,0),
(272,'/api/v1/customer-profile/me','2026-03-16 10:05:25.094231','','POST','CUSTOMERPROFILE','Create Current User Profile',NULL,NULL,0),
(273,'/api/v1/addresses/me','2026-03-16 10:05:25.096821','','POST','ADDRESS','Create Current User Address',NULL,NULL,0),
(274,'/api/v1/addresses/me/{id}','2026-03-16 10:05:25.099350','','DELETE','ADDRESS','Delete Current User Address',NULL,NULL,0),
(275,'/api/v1/customer-profile/me','2026-03-16 10:05:25.102373','','PUT','CUSTOMERPROFILE','Update Current User Profile',NULL,NULL,0),
(276,'/api/v1/addresses/me/{id}','2026-03-16 10:05:25.102821','','GET','ADDRESS','Get Current User Address By Id',NULL,NULL,0);
/*!40000 ALTER TABLE `permissions` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `roles` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `active` bit(1) NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `created_by` varchar(255) DEFAULT NULL,
  `description` varchar(255) DEFAULT NULL,
  `name` varchar(255) NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `updated_by` varchar(255) DEFAULT NULL,
  `version` bigint(20) NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_role_name` (`name`)
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `roles` WRITE;
/*!40000 ALTER TABLE `roles` DISABLE KEYS */;
INSERT INTO `roles` VALUES
(1,0x01,'2026-01-22 16:17:11.955961','','Super admin with full access','ADMIN',NULL,NULL,0),
(2,0x01,'2026-01-28 08:22:10.829543','','DRIVER role with full permissions','DRIVER',NULL,NULL,0),
(3,0x01,'2026-01-28 08:22:10.912549','','CUSTOMER role with full permissions','CUSTOMER',NULL,NULL,0),
(4,0x01,'2026-01-28 08:22:10.974041','','RESTAURANT role with full permissions','RESTAURANT',NULL,NULL,0);
/*!40000 ALTER TABLE `roles` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `users` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `address` varchar(255) DEFAULT NULL,
  `age` int(11) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `created_by` varchar(255) DEFAULT NULL,
  `email` varchar(255) NOT NULL,
  `gender` enum('MALE','FEMALE','OTHER') DEFAULT NULL,
  `is_active` bit(1) DEFAULT NULL,
  `name` varchar(255) DEFAULT NULL,
  `password` varchar(255) NOT NULL,
  `phone_number` varchar(255) DEFAULT NULL,
  `refresh_token` mediumtext DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `updated_by` varchar(255) DEFAULT NULL,
  `role_id` bigint(20) DEFAULT NULL,
  `account_blocked` bit(1) NOT NULL DEFAULT b'0',
  `session_id` varchar(36) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK6dotkott2kjsp8vw4d0m25fb7` (`email`),
  KEY `FKp56c1712k691lhsyewcssf40f` (`role_id`),
  CONSTRAINT `FKp56c1712k691lhsyewcssf40f` FOREIGN KEY (`role_id`) REFERENCES `roles` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=47 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `users` WRITE;
/*!40000 ALTER TABLE `users` DISABLE KEYS */;
INSERT INTO `users` VALUES
(1,'tp hcm',25,'2026-01-22 16:17:12.136806','','restaurant@gmail.com','FEMALE',0x01,'restaurant','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,'2026-11-02 16:17:10.095856','restaurant@gmail.com',4,0x00,NULL),
(2,'tp hcm',27,'2026-01-22 16:17:12.207940','','restaurant2@gmail.com','MALE',0x01,'restaurant2','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,4,0x00,NULL),
(3,'tp hcm',28,'2026-01-22 16:17:12.287260','','restaurant3@gmail.com','FEMALE',0x01,'restaurant3','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,4,0x00,NULL),
(4,'tp hcm',29,'2026-01-22 16:17:12.379838','','restaurant4@gmail.com','MALE',0x01,'restaurant4','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,4,0x00,NULL),
(5,'tp hcm',30,'2026-01-22 16:17:12.460825','','restaurant5@gmail.com','FEMALE',0x01,'restaurant5','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,'2026-11-05 14:20:05.389752','restaurant5@gmail.com',4,0x00,NULL),
(6,'tp hcm',31,'2026-01-22 16:17:12.535773','','restaurant6@gmail.com','MALE',0x01,'restaurant6','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,4,0x00,NULL),
(7,'tp hcm',32,'2026-01-22 16:17:12.605458','','restaurant7@gmail.com','FEMALE',0x01,'restaurant7','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,4,0x00,NULL),
(8,'tp hcm',33,'2026-01-22 16:17:12.673567','','restaurant8@gmail.com','MALE',0x01,'restaurant8','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,4,0x00,NULL),
(9,'tp hcm',34,'2026-01-22 16:17:12.744639','','restaurant9@gmail.com','FEMALE',0x01,'restaurant9','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,4,0x00,NULL),
(10,'tp hcm',35,'2026-01-22 16:17:12.805954','','restaurant10@gmail.com','MALE',0x01,'restaurant10','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,4,0x00,NULL),
(11,'tp hcm',36,'2026-01-22 16:17:12.876154','','restaurant11@gmail.com','FEMALE',0x01,'restaurant11','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,4,0x00,NULL),
(12,'tp hcm',37,'2026-01-22 16:17:12.938943','','restaurant12@gmail.com','MALE',0x01,'restaurant12','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,4,0x00,NULL),
(13,'tp hcm',38,'2026-01-22 16:17:13.009078','','restaurant13@gmail.com','FEMALE',0x01,'restaurant13','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,4,0x00,NULL),
(14,'tp hcm',39,'2026-01-22 16:17:13.079004','','restaurant14@gmail.com','MALE',0x01,'restaurant14','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,4,0x00,NULL),
(15,'tp hcm',40,'2026-01-22 16:17:13.144206','','restaurant15@gmail.com','FEMALE',0x01,'restaurant15','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,4,0x00,NULL),
(16,'tp hcm',20,'2026-01-22 16:17:13.201613','','admin@gmail.com','MALE',0x01,'admin','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,'2026-11-04 15:42:02.935121','admin@gmail.com',1,0x00,NULL),
(17,'tp hcm',30,'2026-01-22 16:17:13.257956','','driver@gmail.com','MALE',0x01,'driver','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,'2026-11-05 14:20:02.545284','driver@gmail.com',2,0x00,NULL),
(18,'tp hcm',22,'2026-01-22 16:17:13.314528','','customer@gmail.com','FEMALE',0x01,'customer','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,'2026-11-05 15:22:14.977425','customer@gmail.com',3,0x00,NULL),
(19,'tp hcm',22,'2026-01-22 16:17:13.374522','','customer2@gmail.com','FEMALE',0x01,'customer2','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,'2026-04-16 00:29:12.800632','customer2@gmail.com',3,0x00,NULL),
(20,'tp hcm',23,'2026-01-22 16:17:13.431055','','customer3@gmail.com','MALE',0x01,'customer3','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,3,0x00,NULL),
(21,'tp hcm',24,'2026-01-22 16:17:13.487117','','customer4@gmail.com','FEMALE',0x01,'customer4','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,3,0x00,NULL),
(22,'tp hcm',25,'2026-01-22 16:17:13.542979','','customer5@gmail.com','MALE',0x01,'customer5','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,'2026-05-13 13:27:47.942945','customer5@gmail.com',3,0x00,NULL),
(23,'tp hcm',26,'2026-01-22 16:17:13.602505','','customer6@gmail.com','FEMALE',0x01,'customer6','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,3,0x00,NULL),
(24,'tp hcm',27,'2026-01-22 16:17:13.658652','','customer7@gmail.com','MALE',0x01,'customer7','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,3,0x00,NULL),
(25,'tp hcm',28,'2026-01-22 16:17:13.713823','','customer8@gmail.com','FEMALE',0x01,'customer8','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,3,0x00,NULL),
(26,'tp hcm',29,'2026-01-22 16:17:13.768180','','customer9@gmail.com','MALE',0x01,'customer9','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,3,0x00,NULL),
(27,'tp hcm',30,'2026-01-22 16:17:13.822492','','customer10@gmail.com','FEMALE',0x01,'customer10','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,3,0x00,NULL),
(28,'tp hcm',31,'2026-01-22 16:17:13.877049','','customer11@gmail.com','MALE',0x01,'customer11','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,3,0x00,NULL),
(29,'tp hcm',32,'2026-01-22 16:17:13.932697','','customer12@gmail.com','FEMALE',0x01,'customer12','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,3,0x00,NULL),
(30,'tp hcm',33,'2026-01-22 16:17:13.986582','','customer13@gmail.com','MALE',0x01,'customer13','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,3,0x00,NULL),
(31,'tp hcm',34,'2026-01-22 16:17:14.041481','','customer14@gmail.com','FEMALE',0x01,'customer14','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,3,0x00,NULL),
(32,'tp hcm',35,'2026-01-22 16:17:14.098122','','customer15@gmail.com','MALE',0x01,'customer15','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,3,0x00,NULL),
(33,'tp hcm',27,'2026-01-22 16:17:14.153674','','driver2@gmail.com','MALE',0x01,'driver2','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,'2026-04-14 14:16:42.095404','driver2@gmail.com',2,0x00,NULL),
(34,'tp hcm',28,'2026-01-22 16:17:14.209251','','driver3@gmail.com','MALE',0x01,'driver3','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,'2026-05-16 10:03:19.070640','driver3@gmail.com',2,0x00,NULL),
(35,'tp hcm',29,'2026-01-22 16:17:14.264473','','driver4@gmail.com','MALE',0x01,'driver4','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,2,0x00,NULL),
(36,'tp hcm',30,'2026-01-22 16:17:14.318524','','driver5@gmail.com','MALE',0x01,'driver5','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,'2026-03-17 10:24:59.560520','driver5@gmail.com',2,0x00,NULL),
(37,'tp hcm',31,'2026-01-22 16:17:14.374040','','driver6@gmail.com','MALE',0x01,'driver6','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,'2026-03-17 12:17:12.928678','driver6@gmail.com',2,0x00,NULL),
(38,'tp hcm',32,'2026-01-22 16:17:14.428557','','driver7@gmail.com','MALE',0x01,'driver7','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,'2026-03-23 09:35:59.628929','driver7@gmail.com',2,0x00,NULL),
(39,'tp hcm',33,'2026-01-22 16:17:14.483631','','driver8@gmail.com','MALE',0x01,'driver8','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,2,0x00,NULL),
(40,'tp hcm',34,'2026-01-22 16:17:14.538575','','driver9@gmail.com','MALE',0x01,'driver9','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,2,0x00,NULL),
(41,'tp hcm',35,'2026-01-22 16:17:14.593623','','driver10@gmail.com','MALE',0x01,'driver10','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,2,0x00,NULL),
(42,'tp hcm',36,'2026-01-22 16:17:14.648216','','driver11@gmail.com','MALE',0x01,'driver11','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,2,0x00,NULL),
(43,'tp hcm',37,'2026-01-22 16:17:14.701955','','driver12@gmail.com','MALE',0x01,'driver12','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,2,0x00,NULL),
(44,'tp hcm',38,'2026-01-22 16:17:14.757259','','driver13@gmail.com','MALE',0x01,'driver13','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,2,0x00,NULL),
(45,'tp hcm',39,'2026-01-22 16:17:14.811116','','driver14@gmail.com','MALE',0x01,'driver14','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,2,0x00,NULL),
(46,'tp hcm',40,'2026-01-22 16:17:14.867290','','driver15@gmail.com','MALE',0x01,'driver15','$2a$10$v0tYiF155mNAnGuu0H7PHu0l.Rv.NhYsK2xpZ.Naaz1hfjDZSYSWK','0912345678',NULL,NULL,NULL,2,0x00,NULL);
/*!40000 ALTER TABLE `users` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `wallets` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `balance` decimal(15,2) DEFAULT NULL,
  `user_id` bigint(20) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK_sswfdl9fq40xlkove1y5kc7kv` (`user_id`),
  CONSTRAINT `FKc1foyisidw7wqqrkamafuwn4e` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=47 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `wallets` WRITE;
/*!40000 ALTER TABLE `wallets` DISABLE KEYS */;
INSERT INTO `wallets` VALUES
(1,9884000.00,16),
(2,3079692.80,17),
(3,1752400.00,18),
(4,5608707.20,1),
(5,5000000.00,2),
(6,5000000.00,3),
(7,5000000.00,4),
(8,5000000.00,5),
(9,5000000.00,6),
(10,5000000.00,7),
(11,5000000.00,8),
(12,5000000.00,9),
(13,5000000.00,10),
(14,5000000.00,11),
(15,5000000.00,12),
(16,5000000.00,13),
(17,5000000.00,14),
(18,5000000.00,15),
(19,1000000.00,19),
(20,1000000.00,20),
(21,1000000.00,21),
(22,1000000.00,22),
(23,1000000.00,23),
(24,1000000.00,24),
(25,1000000.00,25),
(26,1000000.00,26),
(27,1000000.00,27),
(28,1000000.00,28),
(29,1000000.00,29),
(30,1000000.00,30),
(31,1000000.00,31),
(32,1000000.00,32),
(33,3000000.00,33),
(34,3000000.00,34),
(35,3000000.00,35),
(36,3000000.00,36),
(37,3000000.00,37),
(38,3000000.00,38),
(39,3000000.00,39),
(40,3000000.00,40),
(41,3000000.00,41),
(42,3000000.00,42),
(43,3000000.00,43),
(44,3000000.00,44),
(45,3000000.00,45),
(46,3000000.00,46);
/*!40000 ALTER TABLE `wallets` ENABLE KEYS */;
UNLOCK TABLES;

CREATE DATABASE /*!32312 IF NOT EXISTS*/ `eatzy_restaurant_db` /*!40100 DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_uca1400_ai_ci */;

USE `eatzy_restaurant_db`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `dish_categories` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `display_order` int(11) DEFAULT NULL,
  `name` varchar(255) DEFAULT NULL,
  `slug` varchar(255) DEFAULT NULL,
  `restaurant_id` bigint(20) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKqcru35w5g50pxo504clxlt02n` (`slug`),
  KEY `FKc1ffjt836qf06m7w9k13thbmo` (`restaurant_id`),
  CONSTRAINT `FKc1ffjt836qf06m7w9k13thbmo` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurants` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=46 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `dish_categories` WRITE;
/*!40000 ALTER TABLE `dish_categories` DISABLE KEYS */;
INSERT INTO `dish_categories` VALUES
(1,1,'Cơm Tấm Sài Gòn','com-tam-sai-gon',1),
(2,2,'Món Thêm','mon-them',1),
(3,3,'Canh & Giải Khát','canh-giai-khat',1),
(4,1,'Mẹt Bún Đậu','met-bun-dau',2),
(5,2,'Topping Gọi Thêm','topping-goi-them',2),
(6,3,'Nước Uống','nuoc-uong',2),
(7,1,'Pizza Truyền Thống','pizza-truyen-thong',3),
(8,2,'Mỳ Ý & Salad','my-y-salad',3),
(9,3,'Combo Siêu Tiết Kiệm','combo-sieu-tiet-kiem',3),
(10,1,'Combo Gà Rán','combo-ga-ran',4),
(11,2,'Gà Lẻ Từng Miếng','ga-le-tung-mieng',4),
(12,3,'Khoai Tây & Nước','khoai-tay-nuoc',4),
(13,1,'Beefsteak Thượng Hạng','beefsteak-thuong-hang',5),
(14,1,'Pasta & Spaghetti','pasta-spaghetti',5),
(15,3,'Salad & Soup','salad-soup',5),
(16,1,'Phở Bò','pho-bo',6),
(17,2,'Phở Gà','pho-ga',6),
(18,3,'Món Ăn Kèm','mon-an-kem',6),
(19,1,'Món Mặn Hômcopy Hôm Nay','mon-man-hom-nay',7),
(20,2,'Canh & Rau Xào','canh-rau-xao',7),
(21,3,'Tráng Miệng','trang-mieng',7),
(22,1,'Gà Sốt Hàn Quốc','ga-sot-han-quoc',8),
(23,2,'Cơm Gà Hải Nam','com-ga-hai-nam',8),
(24,3,'Panchan & Tokbokki','panchan-tokbokki',8),
(25,1,'Pizza Hải Sản','pizza-hai-san',9),
(26,2,'Pizza Bò & Gà','pizza-bo-ga',9),
(27,3,'Khai Vị','khai-vi',9),
(28,1,'Bánh Mì Chảo','banh-mi-chao',10),
(29,2,'Bò Né','bo-ne',10),
(30,3,'Sữa Đậu & Nước Ngọt','sua-dau-nuoc-ngot',10),
(31,1,'Bún Bò Đặc Biệt','bun-bo-dac-biet',11),
(32,2,'Bún Bò Truyền Thống','bun-bo-truyen-thong',11),
(33,3,'Giải Khát','giai-khat',11),
(34,1,'Trà Sữa & Trà Trái Cây','tra-sua-tra-trai-cay',12),
(35,2,'Xiên Que & Chiên Rán','xien-que-chien-ran',12),
(36,3,'Gà Lắc','ga-lac',12),
(37,1,'Hủ Tiếu Nam Vang','hu-tieu-nam-vang',13),
(38,2,'Mì Hoành Thánh','mi-hoanh-thanh',13),
(39,3,'Hủ Tiếu Khô','hu-tieu-kho',13),
(40,1,'Pizza Size XXL','pizza-size-xxl',14),
(41,2,'Món Khai Vị','mon-khai-vi',14),
(42,3,'Nước Ngọt Chai Lớn','nuoc-ngot-chai-lon',14),
(43,1,'Cơm Gà Xối Mỡ','com-ga-xoi-mo',15),
(44,2,'Cơm Rang Dưa Bò','com-rang-dua-bo',15),
(45,3,'Canh & Soup','canh-soup',15);
/*!40000 ALTER TABLE `dish_categories` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `dishes` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `availability_quantity` int(11) NOT NULL,
  `description` text DEFAULT NULL,
  `image_url` varchar(255) DEFAULT NULL,
  `name` varchar(255) DEFAULT NULL,
  `price` decimal(10,2) DEFAULT NULL,
  `category_id` bigint(20) DEFAULT NULL,
  `restaurant_id` bigint(20) DEFAULT NULL,
  `version` bigint(20) DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `FKhjecv877f7mugty2rqdb97xox` (`category_id`),
  KEY `FKpslsa9mci7gsfhwukb3mx7s6n` (`restaurant_id`),
  CONSTRAINT `FKhjecv877f7mugty2rqdb97xox` FOREIGN KEY (`category_id`) REFERENCES `dish_categories` (`id`),
  CONSTRAINT `FKpslsa9mci7gsfhwukb3mx7s6n` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurants` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=85 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `dishes` WRITE;
/*!40000 ALTER TABLE `dishes` DISABLE KEYS */;
INSERT INTO `dishes` VALUES
(1,100,'Sườn cốt lết nướng than hoaabvvv','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158186/restaurant/C%C6%A1m%20T%E1%BA%A5m%20B4/b3c46c7f-81cd-49c3-aaae-8306d1e95925.jpg','Cơm Tấm Sườn',35000.00,1,1,0),
(2,100,'Sườn nướng bì chả truyền thống','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158257/restaurant/C%C6%A1m%20T%E1%BA%A5m%20B4/55849d72-4122-4c60-a0d0-05517661af1c.webp','Cơm Sườn Bì Chả',45000.00,1,1,0),
(3,100,'Ba rọi nướng đậm đà','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158286/restaurant/C%C6%A1m%20T%E1%BA%A5m%20B4/83b72d92-09b9-4093-869a-07f150a71236.jpg','Cơm Ba Rọi Nướng',38000.00,1,1,0),
(4,100,'Gà góc tư nướng mật ong','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158303/restaurant/C%C6%A1m%20T%E1%BA%A5m%20B4/aa0f6969-a3ff-4133-8fae-74c69d48766f.jpg','Cơm Gà Nướng',40000.00,1,1,0),
(5,200,'Chả trứng hấp','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158335/restaurant/C%C6%A1m%20T%E1%BA%A5m%20B4/cfe5789e-93d4-4fd4-b65a-21656153150c.jpg','Chả Trứng',5000.00,2,1,0),
(6,200,'Bì heo trộn thính','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158351/restaurant/C%C6%A1m%20T%E1%BA%A5m%20B4/3672d26e-ca95-4db5-a23a-949c98336967.jpg','Bì Heo',5000.00,2,1,0),
(7,200,'Trứng ốp la','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158368/restaurant/C%C6%A1m%20T%E1%BA%A5m%20B4/030c1e5b-db40-401b-bc71-6a8cc389c168.jpg','Trứng Ốp L',6000.00,2,1,0),
(8,50,'Canh khổ qua dồn thịt','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158458/restaurant/C%C6%A1m%20T%E1%BA%A5m%20B4/41c45682-aa6e-468e-9a87-912fbaa7500.jpg','Canh Khổ Qua',12000.00,3,1,0),
(9,100,'Đầy đủ các loại topping','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158549/restaurant/B%C3%BAn%20%C4%90%E1%BA%ADu%20M%E1%BA%AFm%20T%C3%B4m%20C%C3%B4%20Hai/a2e66b07-113c-470b-813b-553d8e549d52.jpg','Bún Đậu Tá Lả',55000.00,4,2,0),
(10,100,'Bún và đậu hũ chiên','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158572/restaurant/B%C3%BAn%20%C4%90%E1%BA%ADu%20M%E1%BA%AFm%20T%C3%B4m%20C%C3%B4%20Hai/5725559c-21a5-4aea-aed2-11183d9b883e.jpg','Bún Đậu Truyền Thống',30000.00,4,2,0),
(11,100,'Thêm thịt chân giò luộc','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158594/restaurant/B%C3%BAn%20%C4%90%E1%BA%ADu%20M%E1%BA%AFm%20T%C3%B4m%20C%C3%B4%20Hai/16654eda-bd55-4010-a888-0a5fe816228d.jpg','Bún Đậu Thịt Luộc',40000.00,4,2,0),
(12,150,'Chả cốm Hà Nội','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158622/restaurant/B%C3%BAn%20%C4%90%E1%BA%ADu%20M%E1%BA%AFm%20T%C3%B4m%20C%C3%B4%20Hai/c370fca3-41a0-496b-944f-5a1b144fe4df.webp','Chả Cốm',15000.00,5,2,0),
(13,150,'Nem chua rán','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158759/restaurant/B%C3%BAn%20%C4%90%E1%BA%ADu%20M%E1%BA%AFm%20T%C3%B4m%20C%C3%B4%20Hai/e1f10a8a-af14-4798-9dce-7af9d1bb79dd.jpg','Nem Chua Rán',30000.00,5,2,0),
(14,150,'Dồi sụn nướng','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158670/restaurant/B%C3%BAn%20%C4%90%E1%BA%ADu%20M%E1%BA%AFm%20T%C3%B4m%20C%C3%B4%20Hai/d011f86e-9381-4bd5-9768-027e4ee8c586.jpg','Dồi Sụn',25000.00,5,2,0),
(15,200,'Nước sấu ngâm','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158692/restaurant/B%C3%BAn%20%C4%90%E1%BA%ADu%20M%E1%BA%AFm%20T%C3%B4m%20C%C3%B4%20Hai/b36590bd-b2ee-48e1-ae61-ce1eebc83189.jpg','Nước Sấu',15000.00,6,2,0),
(16,100,'Pizza phô mai mozzarella','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158867/restaurant/Pizza%20Sinh%20Vi%C3%AAn/ebdecb2c-2134-45ba-90ff-d15e60721601.webp','Pizza Phô Mai',60000.00,7,3,0),
(17,100,'Pizza xúc xích Pepperoni','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158933/restaurant/Pizza%20Sinh%20Vi%C3%AAn/f1d0a6c7-b0a9-4b30-a593-f7bad8f977c5.jpg','Pizza Pepperoni',70000.00,7,3,0),
(18,100,'Pizza thịt dăm bông và dứa','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158967/restaurant/Pizza%20Sinh%20Vi%C3%AAn/dda16c4f-6484-49f4-b2fb-1f152150b5bf.webp','Pizza Hawaii',75000.00,7,3,0),
(19,100,'Pizza bò bằm sốt BBQ','https://res.cloudinary.com/durzk8qz6/image/upload/v1769158999/restaurant/Pizza%20Sinh%20Vi%C3%AAn/4aa34833-758c-4bf1-9ea6-2539b71d94f7.jpg','Pizza Bò BBQ',80000.00,7,3,0),
(20,100,'Mỳ ý sốt cà chua bò bằm','https://res.cloudinary.com/durzk8qz6/image/upload/v1769159025/restaurant/Pizza%20Sinh%20Vi%C3%AAn/7e62e2f1-306f-4ebc-a7cf-91e82eab028a.jpg','Mỳ Ý Bolognese',35000.00,8,3,0),
(21,100,'Combo tiết kiệm cho nhóm','https://res.cloudinary.com/durzk8qz6/image/upload/v1769159083/restaurant/Pizza%20Sinh%20Vi%C3%AAn/f6bbb12d-9453-44a7-93a7-6285cbae6134.jpg','Combo Bạn Bè',120000.00,9,3,0),
(22,100,'Gà rán truyền thống da giòn','https://res.cloudinary.com/durzk8qz6/image/upload/v1769159214/restaurant/G%C3%A0%20R%C3%A1n%20KTX/29afc657-bd60-4389-8034-7f11032ef9f4.jpg','Gà Rán Truyền Thống',30000.00,11,4,0),
(23,100,'Gà rán sốt cay','https://res.cloudinary.com/durzk8qz6/image/upload/v1769159230/restaurant/G%C3%A0%20R%C3%A1n%20KTX/c5ede797-2c13-4fe7-879d-46d1e80c6994.jpg','Gà Rán Sốt Cay',35000.00,11,4,0),
(24,100,'Gà viên chiên giòn','https://res.cloudinary.com/durzk8qz6/image/upload/v1769159251/restaurant/G%C3%A0%20R%C3%A1n%20KTX/18cf510d-52b0-461e-b5cf-be4b69dfba66.jpg','Gà Viên Popcorn',30000.00,11,4,0),
(25,100,'Khoai tây chiên','https://res.cloudinary.com/durzk8qz6/image/upload/v1769159268/restaurant/G%C3%A0%20R%C3%A1n%20KTX/1666f12c-5de6-4432-b796-75d670529cf2.jpg','Khoai Tây Chiên',15000.00,12,4,0),
(26,100,'Khoai tây lắc phô mai','https://res.cloudinary.com/durzk8qz6/image/upload/v1769159312/restaurant/G%C3%A0%20R%C3%A1n%20KTX/1bd9e459-b430-46e7-88f1-c71fc4c3f47d.webp','Khoai Tây Lắc Phô Mai',20000.00,12,4,0),
(27,50,'Bò bít tết thăn ngoại','https://res.cloudinary.com/durzk8qz6/image/upload/v1769159402/restaurant/Bistro%20%C3%82u%20L%E1%BA%A1c/20045f74-9c99-43a4-b1e6-a4df88166551.jpg','Bò Bít Tết',85000.00,13,5,2),
(28,50,'Bò lúc lắc khoai tây','https://res.cloudinary.com/durzk8qz6/image/upload/v1769159419/restaurant/Bistro%20%C3%82u%20L%E1%BA%A1c/4ec6084b-a056-4688-af84-edf4d44a5aa4.jpg','Bò Lúc Lắc',75000.00,13,5,0),
(29,60,'Mỳ ý sốt kem nấm','https://res.cloudinary.com/durzk8qz6/image/upload/v1769159436/restaurant/Bistro%20%C3%82u%20L%E1%BA%A1c/320ce3cf-f052-41b4-9f4d-01a830d6d9d6.jpg','Mỳ Ý Carbonara',60000.00,14,5,0),
(30,60,'Mỳ ý hải sản','https://res.cloudinary.com/durzk8qz6/image/upload/v1769159464/restaurant/Bistro%20%C3%82u%20L%E1%BA%A1c/f19d7ad2-96ff-4afe-9315-ab68839987bd.jpg','Mỳ Ý Hải Sản',65000.00,14,5,0),
(31,50,'Salad cá ngừ','https://res.cloudinary.com/durzk8qz6/image/upload/v1769159481/restaurant/Bistro%20%C3%82u%20L%E1%BA%A1c/c2b6f53b-7260-4460-b886-d34a400cc649.jpg','Salad Cá Ngừ',45000.00,15,5,0),
(32,50,'Soup bí đỏ kem tươi','https://res.cloudinary.com/durzk8qz6/image/upload/v1769159504/restaurant/Bistro%20%C3%82u%20L%E1%BA%A1c/b67cf657-ccea-42a0-a81b-7095e447abea.jpg','Soup Bí Đỏ',35000.00,15,5,0),
(33,100,'Phở bò tái','https://res.cloudinary.com/durzk8qz6/image/upload/v1769160588/restaurant/Ph%E1%BB%9F%20B%C3%B2%20Gia%20Truy%E1%BB%81n%2024h/453b257d-5845-4cd2-ad79-01b1d0ed55c2.jpg','Phở Tái',45000.00,16,6,0),
(34,100,'Phở bò chín','https://res.cloudinary.com/durzk8qz6/image/upload/v1769160643/restaurant/Ph%E1%BB%9F%20B%C3%B2%20Gia%20Truy%E1%BB%81n%2024h/da65124e-10c6-4297-8129-74fa47e92b4f.webp','Phở Chín',45000.00,16,6,0),
(35,100,'Phở tái nạm','https://res.cloudinary.com/durzk8qz6/image/upload/v1769160691/restaurant/Ph%E1%BB%9F%20B%C3%B2%20Gia%20Truy%E1%BB%81n%2024h/553184df-ac45-40e7-82c0-a78867d59209.jpg','Phở Tái Nạm',50000.00,16,6,0),
(36,100,'Phở gà ta xé','https://res.cloudinary.com/durzk8qz6/image/upload/v1769160794/restaurant/Ph%E1%BB%9F%20B%C3%B2%20Gia%20Truy%E1%BB%81n%2024h/7d5b5f29-ce2f-4b53-a3bc-cc334d877291.jpg','Phở Gà Ta',45000.00,17,6,0),
(37,200,'Quẩy giòn','https://res.cloudinary.com/durzk8qz6/image/upload/v1769160729/restaurant/Ph%E1%BB%9F%20B%C3%B2%20Gia%20Truy%E1%BB%81n%2024h/5134dd76-3c6b-49bd-832b-4f61e3db99e9.webp','Quẩy',5000.00,18,6,0),
(38,100,'Trứng gà trần','https://res.cloudinary.com/durzk8qz6/image/upload/v1769160750/restaurant/Ph%E1%BB%9F%20B%C3%B2%20Gia%20Truy%E1%BB%81n%2024h/e966c929-72bc-4837-822d-dc67f51437a7.webp','Trứng Trần',8000.00,18,6,0),
(39,80,'Thịt kho tàu nước dừa','https://res.cloudinary.com/durzk8qz6/image/upload/v1769160865/restaurant/C%C6%A1m%20M%E1%BA%B9%20N%E1%BA%A5u%20B3/8336ca47-c6db-4bee-90ea-5cfdfc549f94.jpg','Cơm Thịt Kho Tàu',35000.00,19,7,0),
(40,80,'Cá lóc kho tộ','https://res.cloudinary.com/durzk8qz6/image/upload/v1769160882/restaurant/C%C6%A1m%20M%E1%BA%B9%20N%E1%BA%A5u%20B3/1dcc4aa4-3c9c-49b0-b9a8-a4021cc88230.jpg','Cơm Cá Kho Tộ',35000.00,19,7,0),
(41,80,'Gà xào sả ớt','https://res.cloudinary.com/durzk8qz6/image/upload/v1769160912/restaurant/C%C6%A1m%20M%E1%BA%B9%20N%E1%BA%A5u%20B3/17d8bc94-11f7-45c7-8577-703f76b36ce8.webp','Cơm Gà Xào Sả Ớt',35000.00,19,7,0),
(42,80,'Đậu hũ nhồi thịt sốt cà','https://res.cloudinary.com/durzk8qz6/image/upload/v1769160926/restaurant/C%C6%A1m%20M%E1%BA%B9%20N%E1%BA%A5u%20B3/0aa9aab4-b079-408a-b675-0ce6fb3071f6.jpg','Cơm Đậu Hũ Nhồi Thịt',30000.00,19,7,0),
(43,100,'Canh chua cá hú','https://res.cloudinary.com/durzk8qz6/image/upload/v1769160942/restaurant/C%C6%A1m%20M%E1%BA%B9%20N%E1%BA%A5u%20B3/d9ae0782-0205-4812-b07c-9c42c8727521.jpg','Canh Chua',15000.00,20,7,0),
(44,100,'Canh rau ngót nấu tôm','https://res.cloudinary.com/durzk8qz6/image/upload/v1769160961/restaurant/C%C6%A1m%20M%E1%BA%B9%20N%E1%BA%A5u%20B3/8735abcc-30a0-456a-ae2d-fc7da65d6dee.jpg','Canh Rau Ngót',10000.00,20,7,0),
(45,80,'Gà sốt cay Hàn Quốc','https://res.cloudinary.com/durzk8qz6/image/upload/v1769161188/restaurant/G%C3%A0%20R%C3%A1n%20Oppa/5b782c1d-e756-4445-9f5b-6cd1904d9536.jpg','Gà Sốt Cay Yangnyeom',50000.00,22,8,0),
(46,80,'Gà sốt mật ong','https://res.cloudinary.com/durzk8qz6/image/upload/v1769161205/restaurant/G%C3%A0%20R%C3%A1n%20Oppa/8246c63d-e691-457a-94cf-1265a5b36077.jpg','Gà Sốt Mật Ong',50000.00,22,8,0),
(47,80,'Gà sốt tương tỏi','https://res.cloudinary.com/durzk8qz6/image/upload/v1769161222/restaurant/G%C3%A0%20R%C3%A1n%20Oppa/f4c30193-5067-4381-83aa-512ca9ee58ff.jpg','Gà Sốt Tương Tỏi',50000.00,22,8,0),
(48,80,'Cơm đùi gà sốt Teriyaki','https://res.cloudinary.com/durzk8qz6/image/upload/v1769161245/restaurant/G%C3%A0%20R%C3%A1n%20Oppa/538da684-6cbd-4348-93cf-dcb444123e53.jpg','Cơm Gà Teriyaki',45000.00,23,8,0),
(49,100,'Bánh gạo cay','https://res.cloudinary.com/durzk8qz6/image/upload/v1769161276/restaurant/G%C3%A0%20R%C3%A1n%20Oppa/833e8fd6-95c0-430a-965c-aa43315455ec.webp','Tokbokki',35000.00,24,8,0),
(50,100,'Canh rong biển','https://res.cloudinary.com/durzk8qz6/image/upload/v1769161298/restaurant/G%C3%A0%20R%C3%A1n%20Oppa/98bf4cbb-32d0-44fe-990f-40305cb36d5e.webp','Canh Rong Biển',15000.00,24,8,0),
(51,80,'Pizza tôm và mực','https://res.cloudinary.com/durzk8qz6/image/upload/v1769170880/restaurant/The%20Pizza%20House/6ea76992-0440-439c-b24d-8fa7c78ba9d8.jpg','Pizza Hải Sản',110000.00,25,9,0),
(52,80,'Pizza cá ngừ đại dương','https://res.cloudinary.com/durzk8qz6/image/upload/v1769161604/restaurant/The%20Pizza%20House/63bf475b-ded4-460f-b1db-47d2ef95d552.jpg','Pizza Cá Ngừ',100000.00,25,9,0),
(53,80,'Pizza gà nướng nấm','https://res.cloudinary.com/durzk8qz6/image/upload/v1769161618/restaurant/The%20Pizza%20House/a67f79e2-11e6-4273-8346-6df2064380af.jpg','Pizza Gà Nấm',95000.00,26,9,0),
(54,80,'Khoai tây múi cau','https://res.cloudinary.com/durzk8qz6/image/upload/v1769161659/restaurant/The%20Pizza%20House/5f1df7d9-fad4-4644-aca3-c64319c41a6c.jpg','Khoai Tây Múi Cau',35000.00,27,9,0),
(55,80,'Mực vòng chiên giòn','https://res.cloudinary.com/durzk8qz6/image/upload/v1769161675/restaurant/The%20Pizza%20House/c1da3574-0fd9-4994-9211-8d4406d3ba02.jpg','Mực Vòng Chiên',55000.00,27,9,0),
(56,100,'Pate, trứng, chả lụa, xíu mại','https://res.cloudinary.com/durzk8qz6/image/upload/v1769162067/restaurant/B%C3%A1nh%20M%C3%AC%20Ch%E1%BA%A3o%203%20Ngon/384d6576-ab99-49c0-9c17-a95f4a3dde64.jpg','Bánh Mì Chảo Thập Cẩm',35000.00,28,10,0),
(57,100,'Xíu mại sốt cà','https://res.cloudinary.com/durzk8qz6/image/upload/v1769162083/restaurant/B%C3%A1nh%20M%C3%AC%20Ch%E1%BA%A3o%203%20Ngon/3af765f0-ed46-4a11-bfd3-e701373cb697.jpg','Bánh Mì Chảo Xíu Mại',30000.00,28,10,0),
(58,100,'Bò né trứng ốp la','https://res.cloudinary.com/durzk8qz6/image/upload/v1769162099/restaurant/B%C3%A1nh%20M%C3%AC%20Ch%E1%BA%A3o%203%20Ngon/b3a6c36b-847b-4240-86ae-1a312986a9ac.jpg','Bò Né',45000.00,29,10,0),
(59,100,'Sữa đậu nành','https://res.cloudinary.com/durzk8qz6/image/upload/v1769162130/restaurant/B%C3%A1nh%20M%C3%AC%20Ch%E1%BA%A3o%203%20Ngon/f1484af9-8ec9-4c81-9ce7-b186bf50ba5a.jpg','Sữa Đậu Nành',10000.00,30,10,0),
(60,100,'Sữa bắp','https://res.cloudinary.com/durzk8qz6/image/upload/v1769162147/restaurant/B%C3%A1nh%20M%C3%AC%20Ch%E1%BA%A3o%203%20Ngon/7828ae33-852f-4d88-bf88-39c0002297c4.jpg','Sữa Bắp',12000.00,30,10,0),
(61,100,'Đầy đủ giò, nạm, gân, chả','https://res.cloudinary.com/durzk8qz6/image/upload/v1769168120/restaurant/B%C3%BAn%20B%C3%B2%20Hu%E1%BA%BF%20O%20N%E1%BB%9F/c6caa660-866c-4c26-878a-603105c5d895.jpg','Bún Bò Đặc Biệt',50000.00,31,11,0),
(62,100,'Bún bò giò heo','https://res.cloudinary.com/durzk8qz6/image/upload/v1769168167/restaurant/B%C3%BAn%20B%C3%B2%20Hu%E1%BA%BF%20O%20N%E1%BB%9F/1b2528f6-0655-44bf-bc15-6e3c90598200.jpg','Bún Bò Giò Heo',40000.00,32,11,0),
(63,100,'Bún bò nạm','https://res.cloudinary.com/durzk8qz6/image/upload/v1769168184/restaurant/B%C3%BAn%20B%C3%B2%20Hu%E1%BA%BF%20O%20N%E1%BB%9F/d855e078-bb36-4079-8b1f-d20ea1fbc264.jpg','Bún Bò Nạm',40000.00,32,11,0),
(64,100,'Bún bò tái','https://res.cloudinary.com/durzk8qz6/image/upload/v1769168213/restaurant/B%C3%BAn%20B%C3%B2%20Hu%E1%BA%BF%20O%20N%E1%BB%9F/b303fab9-66d5-4a75-80ee-a4909f8b295a.webp','Bún Bò Tái',40000.00,32,11,0),
(65,100,'Nước mía tắc','https://res.cloudinary.com/durzk8qz6/image/upload/v1769168230/restaurant/B%C3%BAn%20B%C3%B2%20Hu%E1%BA%BF%20O%20N%E1%BB%9F/f2603cf2-240a-4c83-86b7-4a09990c6fa0.jpg','Nước Mía',10000.00,33,11,0),
(66,100,'Trà sữa trân châu','https://res.cloudinary.com/durzk8qz6/image/upload/v1769168719/restaurant/%C4%82n%20V%E1%BA%B7t%20E1/182f8acf-e279-461e-b910-20cd67f71ee8.webp','Trà Sữa',20000.00,34,12,0),
(67,100,'Trà đào cam sả','https://res.cloudinary.com/durzk8qz6/image/upload/v1769168744/restaurant/%C4%82n%20V%E1%BA%B7t%20E1/3c2e3b28-8073-4d0d-8ac0-bf39af169500.webp','Trà Đào Cam Sả',25000.00,34,12,0),
(68,100,'Cá viên chiên','https://res.cloudinary.com/durzk8qz6/image/upload/v1769168761/restaurant/%C4%82n%20V%E1%BA%B7t%20E1/39f7c9d3-8f7d-4c3c-9ca0-28d7b4d193d8.jpg','Cá Viên Chiên',15000.00,35,12,0),
(69,100,'Bò viên chiên','https://res.cloudinary.com/durzk8qz6/image/upload/v1769168794/restaurant/%C4%82n%20V%E1%BA%B7t%20E1/dc993f6f-fa01-4626-a795-bb74f52e7c85.webp','Bò Viên Chiên',15000.00,35,12,0),
(70,100,'Xúc xích đức','https://res.cloudinary.com/durzk8qz6/image/upload/v1769168812/restaurant/%C4%82n%20V%E1%BA%B7t%20E1/55d8e60d-3f5f-4d99-9e80-48b8dc4747f9.jpg','Xúc Xích Đức',15000.00,35,12,0),
(71,100,'Gà lắc phô mai','https://res.cloudinary.com/durzk8qz6/image/upload/v1769168840/restaurant/%C4%82n%20V%E1%BA%B7t%20E1/8c778ea2-0133-4103-9f54-73ed9f78cc98.webp','Gà Lắc Phô Mai',25000.00,36,12,0),
(72,100,'Hủ tiếu Nam Vang','https://res.cloudinary.com/durzk8qz6/image/upload/v1769168933/restaurant/H%E1%BB%A7%20Ti%E1%BA%BFu%20M%C3%AC%20%C4%90%C3%AAm/958f0954-7f61-4d12-8aa5-f25c2267405b.webp','Hủ Tiếu Nam Vang',35000.00,37,13,0),
(73,100,'Hủ tiếu xương ống','https://res.cloudinary.com/durzk8qz6/image/upload/v1769168949/restaurant/H%E1%BB%A7%20Ti%E1%BA%BFu%20M%C3%AC%20%C4%90%C3%AAm/c9c7d148-29d4-4dcb-913f-eb50901bdabb.jpg','Hủ Tiếu Xương',30000.00,37,13,0),
(74,100,'Mì hoành thánh xá xíu','https://res.cloudinary.com/durzk8qz6/image/upload/v1769168964/restaurant/H%E1%BB%A7%20Ti%E1%BA%BFu%20M%C3%AC%20%C4%90%C3%AAm/0528374c-f084-449b-b8fc-fe2063b054b5.jpg','Mì Hoành Thánh',35000.00,38,13,0),
(75,100,'Hủ tiếu khô sốt dầu hào','https://res.cloudinary.com/durzk8qz6/image/upload/v1769168988/restaurant/H%E1%BB%A7%20Ti%E1%BA%BFu%20M%C3%AC%20%C4%90%C3%AAm/a736078e-b3b5-49c3-8d4b-3d2c94a3acf7.jpg','Hủ Tiếu Khô',35000.00,39,13,0),
(76,50,'Pizza khổng lồ mix 2 vị','https://res.cloudinary.com/durzk8qz6/image/upload/v1769169092/restaurant/Big%20Size%20Pizza/338debbb-70a1-49fd-a8b7-cd2596b11598.webp','Pizza Khổng Lồ',250000.00,40,14,0),
(77,50,'Salad Ceasar','https://res.cloudinary.com/durzk8qz6/image/upload/v1769169114/restaurant/Big%20Size%20Pizza/9d7f0569-156f-4880-8410-9eb344f54859.jpg','Salad Ceasar',50000.00,41,14,0),
(78,50,'Cánh gà nướng BBQ','https://res.cloudinary.com/durzk8qz6/image/upload/v1769169128/restaurant/Big%20Size%20Pizza/328a2855-58f4-4082-a86e-fbac489cefbe.jpg','Cánh Gà BBQ',60000.00,41,14,0),
(79,100,'Coca Cola 1.5L','https://res.cloudinary.com/durzk8qz6/image/upload/v1769169141/restaurant/Big%20Size%20Pizza/f9b904fd-ec9c-44cd-a6d5-fa0abe062722.jpg','Coca Cola Chai Lớn',20000.00,42,14,0),
(80,100,'Cơm gà xối mỡ','https://res.cloudinary.com/durzk8qz6/image/upload/v1769169246/restaurant/C%C6%A1m%20G%C3%A0%20X%E1%BB%91i%20M%E1%BB%A1%20123/22aee2cd-44c2-40d9-b5bf-6494fcb7c1b8.jpg','Cơm Gà Xối Mỡ',40000.00,43,15,0),
(81,100,'Cơm chiên dương châu','https://res.cloudinary.com/durzk8qz6/image/upload/v1769169279/restaurant/C%C6%A1m%20G%C3%A0%20X%E1%BB%91i%20M%E1%BB%A1%20123/8907751f-9d5e-428e-ba5b-75cae8682bed.webp','Cơm Chiên Dương Châu',35000.00,43,15,0),
(82,100,'Cơm rang dưa bò','https://res.cloudinary.com/durzk8qz6/image/upload/v1769169301/restaurant/C%C6%A1m%20G%C3%A0%20X%E1%BB%91i%20M%E1%BB%A1%20123/3d45f9f6-b76d-409e-84bc-f84a70d0736a.jpg','Cơm Rang Dưa Bò',45000.00,44,15,0),
(83,100,'Cơm bò lúc lắc','https://res.cloudinary.com/durzk8qz6/image/upload/v1769169328/restaurant/C%C6%A1m%20G%C3%A0%20X%E1%BB%91i%20M%E1%BB%A1%20123/64b6455c-46f8-47d7-9b73-f6fdcb2d6e44.jpg','Cơm Bò Lúc Lắc',50000.00,44,15,0),
(84,100,'Canh rong biển thịt bằm','https://res.cloudinary.com/durzk8qz6/image/upload/v1769169351/restaurant/C%C6%A1m%20G%C3%A0%20X%E1%BB%91i%20M%E1%BB%A1%20123/95fc4e6d-5e2e-4bc4-bd4d-9d007fa22d4e.webp','Canh Rong Biển',10000.00,45,15,0);
/*!40000 ALTER TABLE `dishes` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `event_outbox` (
  `attempts` int(11) NOT NULL,
  `published` bit(1) NOT NULL,
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `next_attempt_at` datetime(6) DEFAULT NULL,
  `published_at` datetime(6) DEFAULT NULL,
  `topic` varchar(80) NOT NULL,
  `message_key` varchar(120) DEFAULT NULL,
  `payload_type` varchar(180) NOT NULL,
  `payload` longtext NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_event_outbox_due` (`published`,`next_attempt_at`)
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `event_outbox` WRITE;
/*!40000 ALTER TABLE `event_outbox` DISABLE KEYS */;
INSERT INTO `event_outbox` VALUES
(2,0x01,1,'2026-11-04 15:48:35.758997','2026-11-04 15:48:06.273711','search_events_topic',NULL,'java.util.Map','{\"restaurantTypeIds\":[2,4],\"action\":\"RESTAURANT_VIEWED\",\"restaurantId\":5,\"userId\":18,\"eventId\":\"f770c097-d8c4-4046-a59e-7d03b6f7eea1\"}'),
(1,0x01,2,'2026-11-05 13:42:36.685357','2026-11-05 13:42:10.606089','search_events_topic',NULL,'java.util.Map','{\"restaurantTypeIds\":[2,4],\"action\":\"RESTAURANT_VIEWED\",\"restaurantId\":5,\"userId\":18,\"eventId\":\"b9334a84-a3a2-4770-8759-cdac5d81127b\"}'),
(2,0x01,3,'2026-11-05 14:02:49.552920','2026-11-05 14:02:19.578004','search_events_topic',NULL,'java.util.Map','{\"restaurantTypeIds\":[2,4],\"action\":\"RESTAURANT_VIEWED\",\"restaurantId\":5,\"userId\":17,\"eventId\":\"e457329b-e182-4eec-b80f-ba58f0919e06\"}'),
(1,0x01,4,'2026-11-05 14:18:57.067461','2026-11-05 14:18:27.471826','search_events_topic',NULL,'java.util.Map','{\"restaurantTypeIds\":[2,4],\"action\":\"RESTAURANT_VIEWED\",\"restaurantId\":5,\"userId\":18,\"eventId\":\"f7d26145-0434-4a8a-b630-167b097c303b\"}');
/*!40000 ALTER TABLE `event_outbox` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `flyway_schema_history` (
  `installed_rank` int(11) NOT NULL,
  `version` varchar(50) DEFAULT NULL,
  `description` varchar(200) NOT NULL,
  `type` varchar(20) NOT NULL,
  `script` varchar(1000) NOT NULL,
  `checksum` int(11) DEFAULT NULL,
  `installed_by` varchar(100) NOT NULL,
  `installed_on` timestamp NOT NULL DEFAULT current_timestamp(),
  `execution_time` int(11) NOT NULL,
  `success` tinyint(1) NOT NULL,
  PRIMARY KEY (`installed_rank`),
  KEY `flyway_schema_history_s_idx` (`success`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `flyway_schema_history` WRITE;
/*!40000 ALTER TABLE `flyway_schema_history` DISABLE KEYS */;
INSERT INTO `flyway_schema_history` VALUES
(1,'1','Owner-approved legacy adoption after restored-copy verification','BASELINE','Owner-approved legacy adoption after restored-copy verification',NULL,'root','2026-11-02 16:00:36',0,1),
(2,'2','restaurant type slug uniqueness','SQL','V2__restaurant_type_slug_uniqueness.sql',1112270545,'root','2026-11-02 16:00:36',22,1);
/*!40000 ALTER TABLE `flyway_schema_history` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `menu_option_groups` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `group_name` varchar(255) DEFAULT NULL,
  `max_choices` int(11) DEFAULT NULL,
  `min_choices` int(11) DEFAULT NULL,
  `dish_id` bigint(20) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FK8bberw8cqk3bu8w11jrs3cxpl` (`dish_id`),
  CONSTRAINT `FK8bberw8cqk3bu8w11jrs3cxpl` FOREIGN KEY (`dish_id`) REFERENCES `dishes` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=114 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `menu_option_groups` WRITE;
/*!40000 ALTER TABLE `menu_option_groups` DISABLE KEYS */;
INSERT INTO `menu_option_groups` VALUES
(1,'Chọn loại cơm',1,1,1),
(2,'Canh ăn kèm',1,0,1),
(3,'Chọn loại cơm',1,1,2),
(4,'Canh ăn kèm',1,0,2),
(5,'Chọn loại cơm',1,1,3),
(6,'Canh ăn kèm',1,0,3),
(7,'Chọn loại cơm',1,1,4),
(8,'Canh ăn kèm',1,0,4),
(9,'Yêu cầu',1,0,5),
(10,'Yêu cầu',1,0,6),
(11,'Độ chín trứng',1,1,7),
(12,'Dụng cụ ăn uống',1,1,8),
(13,'Loại mắm chấm',1,1,9),
(14,'Rau sống',1,1,9),
(15,'Loại mắm chấm',1,1,10),
(16,'Rau sống',1,1,10),
(17,'Loại mắm chấm',1,1,11),
(18,'Rau sống',1,1,11),
(19,'Tương chấm',1,0,12),
(20,'Tương chấm',1,0,13),
(21,'Tương chấm',1,0,14),
(22,'Lượng đá',1,1,15),
(23,'Kích thước',1,1,16),
(24,'Đế bánh',1,1,16),
(25,'Kích thước',1,1,17),
(26,'Đế bánh',1,1,17),
(27,'Kích thước',1,1,18),
(28,'Đế bánh',1,1,18),
(29,'Kích thước',1,1,19),
(30,'Đế bánh',1,1,19),
(31,'Phô mai bột',1,0,20),
(32,'Chọn nước ngọt',1,1,21),
(33,'Phần gà',1,1,22),
(34,'Tương chấm',2,1,22),
(35,'Độ cay',1,1,23),
(36,'Bột phô mai',1,0,24),
(37,'Tương chấm',1,1,25),
(38,'Lượng bột phô mai',1,1,26),
(39,'Mức độ chín',1,1,27),
(40,'Loại sốt',1,1,27),
(41,'Bánh mì/Khoai tây',1,1,28),
(42,'Loại sợi mỳ',1,1,29),
(43,'Độ cay',1,1,30),
(44,'Sốt trộn',1,1,31),
(45,'Bánh mì đi kèm',1,0,32),
(46,'Bánh phở',1,1,33),
(47,'Hành & Rau',1,1,33),
(48,'Bánh phở',1,1,34),
(49,'Hành & Rau',1,1,34),
(50,'Bánh phở',1,1,35),
(51,'Hành & Rau',1,1,35),
(52,'Loại da gà',1,1,36),
(53,'Số lượng',1,1,37),
(54,'Độ chín',1,1,38),
(55,'Canh hôm nay',1,0,39),
(56,'Canh hôm nay',1,0,40),
(57,'Canh hôm nay',1,0,41),
(58,'Canh hôm nay',1,0,42),
(59,'Dụng cụ',1,1,43),
(60,'Dụng cụ',1,1,44),
(61,'Cấp độ cay',1,1,45),
(62,'Đồ chua ăn kèm',1,1,45),
(63,'Đồ chua ăn kèm',1,1,46),
(64,'Đồ chua ăn kèm',1,1,47),
(65,'Sốt thêm',1,0,48),
(66,'Topping thêm',3,0,49),
(67,'Dụng cụ',1,1,50),
(68,'Size bánh',1,1,51),
(69,'Viền bánh',1,0,51),
(70,'Size bánh',1,1,52),
(71,'Viền bánh',1,0,52),
(72,'Size bánh',1,1,53),
(73,'Viền bánh',1,0,53),
(74,'Sốt chấm',1,1,54),
(75,'Sốt chấm',1,1,55),
(76,'Độ chín trứng',1,1,56),
(77,'Bánh mì thêm',2,0,56),
(78,'Độ cay',1,1,57),
(79,'Độ chín bò',1,1,58),
(80,'Độ chín trứng',1,1,58),
(81,'Đá/Nóng',1,1,59),
(82,'Đá/Nóng',1,1,60),
(83,'Rau ăn kèm',1,1,61),
(84,'Sa tế',1,1,61),
(85,'Rau ăn kèm',1,1,62),
(86,'Rau ăn kèm',1,1,63),
(87,'Độ tái',1,1,64),
(88,'Lượng đá',1,1,65),
(89,'Mức đường',1,1,66),
(90,'Mức đá',1,1,66),
(91,'Topping',3,0,66),
(92,'Mức đá',1,1,67),
(93,'Tương chấm',1,1,68),
(94,'Tương chấm',1,1,69),
(95,'Tương chấm',1,1,70),
(96,'Vị bột',1,1,71),
(97,'Sợi bánh',1,1,72),
(98,'Khô/Nước',1,1,72),
(99,'Sợi bánh',1,1,73),
(100,'Hành hẹ',1,1,74),
(101,'Loại nước sốt',1,1,75),
(102,'Vị một nửa trái',1,1,76),
(103,'Vị một nửa phải',1,1,76),
(104,'Sốt salad',1,1,77),
(105,'Độ cay',1,1,78),
(106,'Ly đá',1,0,79),
(107,'Phần thịt',1,1,80),
(108,'Nước chấm',1,1,80),
(109,'Tương ớt',1,0,81),
(110,'Canh kèm',1,0,82),
(111,'Độ chín bò',1,1,83),
(112,'Dụng cụ',1,1,84),
(113,'Dụng cụ ăn uống',1,1,1);
/*!40000 ALTER TABLE `menu_option_groups` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `menu_options` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `is_available` bit(1) DEFAULT NULL,
  `name` varchar(255) DEFAULT NULL,
  `price_adjustment` decimal(10,2) DEFAULT NULL,
  `group_id` bigint(20) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FK8ton7oyd8sewcpsx5vo3lt8xe` (`group_id`),
  CONSTRAINT `FK8ton7oyd8sewcpsx5vo3lt8xe` FOREIGN KEY (`group_id`) REFERENCES `menu_option_groups` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=266 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `menu_options` WRITE;
/*!40000 ALTER TABLE `menu_options` DISABLE KEYS */;
INSERT INTO `menu_options` VALUES
(1,0x00,'Cơm tấm thường',0.00,1),
(2,0x00,'Cơm thêm (+5k)',5000.00,1),
(3,0x00,'Ít cơm',0.00,1),
(4,0x01,'Cơm tấm thường',0.00,3),
(5,0x01,'Cơm thêm (+5k)',5000.00,3),
(6,0x01,'Ít cơm',0.00,3),
(7,0x01,'Cơm tấm thường',0.00,5),
(8,0x01,'Cơm thêm (+5k)',5000.00,5),
(9,0x01,'Ít cơm',0.00,5),
(10,0x01,'Cơm tấm thường',0.00,7),
(11,0x01,'Cơm thêm (+5k)',5000.00,7),
(12,0x01,'Ít cơm',0.00,7),
(13,0x00,'Không lấy canh',0.00,2),
(14,0x00,'Canh rong biển (+5k)',5000.00,2),
(15,0x00,'Canh khổ qua (+10k)',10000.00,2),
(16,0x01,'Không lấy canh',0.00,4),
(17,0x01,'Canh rong biển (+5k)',5000.00,4),
(18,0x01,'Canh khổ qua (+10k)',10000.00,4),
(19,0x01,'Không lấy canh',0.00,6),
(20,0x01,'Canh rong biển (+5k)',5000.00,6),
(21,0x01,'Canh khổ qua (+10k)',10000.00,6),
(22,0x01,'Không lấy canh',0.00,8),
(23,0x01,'Canh rong biển (+5k)',5000.00,8),
(24,0x01,'Canh khổ qua (+10k)',10000.00,8),
(25,0x01,'Lấy nước mắm chua ngọt',0.00,9),
(26,0x01,'Lấy nước mắm mặn',0.00,9),
(27,0x01,'Nhiều thính',0.00,10),
(28,0x01,'Ít thính',0.00,10),
(29,0x01,'Trứng chín kỹ',0.00,11),
(30,0x01,'Lòng đào',0.00,11),
(31,0x01,'Lấy muỗng',0.00,12),
(32,0x01,'Không lấy muỗng',0.00,12),
(33,0x01,'Mắm tôm (Pha sẵn)',0.00,13),
(34,0x01,'Nước mắm chua ngọt',0.00,13),
(35,0x01,'Nước tương',0.00,13),
(36,0x01,'Mắm tôm (Pha sẵn)',0.00,15),
(37,0x01,'Nước mắm chua ngọt',0.00,15),
(38,0x01,'Nước tương',0.00,15),
(39,0x01,'Mắm tôm (Pha sẵn)',0.00,17),
(40,0x01,'Nước mắm chua ngọt',0.00,17),
(41,0x01,'Nước tương',0.00,17),
(42,0x01,'Lấy rau đầy đủ',0.00,14),
(43,0x01,'Không lấy rau',0.00,14),
(44,0x01,'Lấy rau đầy đủ',0.00,16),
(45,0x01,'Không lấy rau',0.00,16),
(46,0x01,'Lấy rau đầy đủ',0.00,18),
(47,0x01,'Không lấy rau',0.00,18),
(48,0x01,'Tương ớt',0.00,19),
(49,0x01,'Tương cà',0.00,19),
(50,0x01,'Tương ớt',0.00,20),
(51,0x01,'Tương cà',0.00,20),
(52,0x01,'Tương ớt',0.00,21),
(53,0x01,'Tương đen',0.00,21),
(54,0x01,'100% Đá',0.00,22),
(55,0x01,'50% Đá',0.00,22),
(56,0x01,'Không đá (Ly nhỏ)',0.00,22),
(57,0x01,'Size M (24cm)',0.00,23),
(58,0x01,'Size L (30cm) (+50k)',50000.00,23),
(59,0x01,'Size M (24cm)',0.00,25),
(60,0x01,'Size L (30cm) (+50k)',50000.00,25),
(61,0x01,'Size M (24cm)',0.00,27),
(62,0x01,'Size L (30cm) (+50k)',50000.00,27),
(63,0x01,'Size M (24cm)',0.00,29),
(64,0x01,'Size L (30cm) (+50k)',50000.00,29),
(65,0x01,'Đế dày xốp',0.00,24),
(66,0x01,'Đế mỏng giòn',0.00,24),
(67,0x01,'Đế dày xốp',0.00,26),
(68,0x01,'Đế mỏng giòn',0.00,26),
(69,0x01,'Đế dày xốp',0.00,28),
(70,0x01,'Đế mỏng giòn',0.00,28),
(71,0x01,'Đế dày xốp',0.00,30),
(72,0x01,'Đế mỏng giòn',0.00,30),
(73,0x01,'Lấy phô mai bột',0.00,31),
(74,0x01,'Không lấy',0.00,31),
(75,0x01,'Coca Cola',0.00,32),
(76,0x01,'Pepsi',0.00,32),
(77,0x01,'7Up',0.00,32),
(78,0x01,'Gà ngẫu nhiên',0.00,33),
(79,0x01,'Đùi gà',0.00,33),
(80,0x01,'Má đùi',0.00,33),
(81,0x01,'Cánh gà',0.00,33),
(82,0x01,'Tương ớt',0.00,34),
(83,0x01,'Tương cà',0.00,34),
(84,0x01,'Không cay',0.00,35),
(85,0x01,'Cay vừa',0.00,35),
(86,0x01,'Cay xé lưỡi',0.00,35),
(87,0x01,'Rắc bột phô mai (+5k)',5000.00,36),
(88,0x01,'Không rắc',0.00,36),
(89,0x01,'Nhiều bột phô mai (+5k)',5000.00,38),
(90,0x01,'Bình thường',0.00,38),
(91,0x01,'Tương ớt',0.00,37),
(92,0x01,'Tương cà',0.00,37),
(93,0x01,'Sốt Mayonnaise',0.00,37),
(94,0x01,'Rare (Tái)',0.00,39),
(95,0x01,'Medium Rare (Tái chín)',0.00,39),
(96,0x01,'Medium (Chín vừa)',0.00,39),
(97,0x01,'Well Done (Chín kỹ)',0.00,39),
(98,0x01,'Sốt tiêu đen',0.00,40),
(99,0x01,'Sốt nấm',0.00,40),
(100,0x01,'Sốt rượu vang',0.00,40),
(101,0x01,'Khoai tây chiên',0.00,41),
(102,0x01,'Bánh mì tươi',0.00,41),
(103,0x01,'Khoai nghiền',0.00,41),
(104,0x01,'Sợi tròn (Spaghetti)',0.00,42),
(105,0x01,'Sợi dẹt (Fettuccine)',0.00,42),
(106,0x01,'Không cay',0.00,43),
(107,0x01,'Cay ít',0.00,43),
(108,0x01,'Cay nhiều',0.00,43),
(109,0x01,'Sốt mè rang',0.00,44),
(110,0x01,'Sốt dấm chua ngọt',0.00,44),
(111,0x01,'Lấy bánh mì bơ tỏi (+5k)',5000.00,45),
(112,0x01,'Bánh phở nhỏ (Truyền thống)',0.00,46),
(113,0x01,'Bánh phở to',0.00,46),
(114,0x01,'Bánh phở nhỏ',0.00,48),
(115,0x01,'Bánh phở to',0.00,48),
(116,0x01,'Bánh phở nhỏ',0.00,50),
(117,0x01,'Bánh phở to',0.00,50),
(118,0x01,'Bình thường',0.00,47),
(119,0x01,'Không hành',0.00,47),
(120,0x01,'Nước béo',0.00,47),
(121,0x01,'Bình thường',0.00,49),
(122,0x01,'Không hành',0.00,49),
(123,0x01,'Bình thường',0.00,51),
(124,0x01,'Không hành',0.00,51),
(125,0x01,'Lấy da',0.00,52),
(126,0x01,'Không lấy da',0.00,52),
(127,0x01,'1 Chén (3 cái)',0.00,53),
(128,0x01,'2 Chén (6 cái) (+5k)',5000.00,53),
(129,0x01,'Trần lòng đào',0.00,54),
(130,0x01,'Trần chín',0.00,54),
(131,0x01,'Canh rau ngót',0.00,55),
(132,0x01,'Canh chua',0.00,55),
(133,0x01,'Canh rau ngót',0.00,56),
(134,0x01,'Canh chua',0.00,56),
(135,0x01,'Canh rau ngót',0.00,57),
(136,0x01,'Canh chua',0.00,57),
(137,0x01,'Canh rau ngót',0.00,58),
(138,0x01,'Canh chua',0.00,58),
(139,0x01,'Lấy muỗng',0.00,59),
(140,0x01,'Không lấy muỗng',0.00,59),
(141,0x01,'Lấy muỗng',0.00,60),
(142,0x01,'Không lấy muỗng',0.00,60),
(143,0x01,'Cay ít',0.00,61),
(144,0x01,'Cay vừa',0.00,61),
(145,0x01,'Siêu cay',0.00,61),
(146,0x01,'Củ cải muối',0.00,62),
(147,0x01,'Kimchi',0.00,62),
(148,0x01,'Củ cải muối',0.00,63),
(149,0x01,'Kimchi',0.00,63),
(150,0x01,'Củ cải muối',0.00,64),
(151,0x01,'Kimchi',0.00,64),
(152,0x01,'Thêm sốt Teriyaki',0.00,65),
(153,0x01,'Không thêm',0.00,65),
(154,0x01,'Phủ phô mai (+10k)',10000.00,66),
(155,0x01,'Chả cá Hàn Quốc (+10k)',10000.00,66),
(156,0x01,'Trứng luộc (+5k)',5000.00,66),
(157,0x01,'Size 9 inch (M)',0.00,68),
(158,0x01,'Size 12 inch (L) (+60k)',60000.00,68),
(159,0x01,'Size 9 inch (M)',0.00,70),
(160,0x01,'Size 12 inch (L) (+60k)',60000.00,70),
(161,0x01,'Size 9 inch (M)',0.00,72),
(162,0x01,'Size 12 inch (L) (+60k)',60000.00,72),
(163,0x01,'Viền phô mai (+30k)',30000.00,69),
(164,0x01,'Viền xúc xích (+35k)',35000.00,69),
(165,0x01,'Viền phô mai (+30k)',30000.00,71),
(166,0x01,'Viền xúc xích (+35k)',35000.00,71),
(167,0x01,'Viền phô mai (+30k)',30000.00,73),
(168,0x01,'Viền xúc xích (+35k)',35000.00,73),
(169,0x01,'Tương cà',0.00,74),
(170,0x01,'Tương ớt',0.00,74),
(171,0x01,'Sốt Cocktail',0.00,74),
(172,0x01,'Tương cà',0.00,75),
(173,0x01,'Tương ớt',0.00,75),
(174,0x01,'Sốt TarTar',0.00,75),
(175,0x01,'Lòng đào',0.00,76),
(176,0x01,'Chín kỹ',0.00,76),
(177,0x01,'Lòng đào',0.00,80),
(178,0x01,'Chín kỹ',0.00,80),
(179,0x01,'Thêm 1 ổ (+4k)',4000.00,77),
(180,0x01,'Thêm 2 ổ (+8k)',8000.00,77),
(181,0x01,'Không cay',0.00,78),
(182,0x01,'Có cay (Sa tế)',0.00,78),
(183,0x01,'Bò tái',0.00,79),
(184,0x01,'Bò chín',0.00,79),
(185,0x01,'Dùng lạnh (Đá)',0.00,81),
(186,0x01,'Dùng nóng',0.00,81),
(187,0x01,'Dùng lạnh (Đá)',0.00,82),
(188,0x01,'Dùng nóng',0.00,82),
(189,0x01,'Rau sống',0.00,83),
(190,0x01,'Rau trụng',0.00,83),
(191,0x01,'Không rau',0.00,83),
(192,0x01,'Rau sống',0.00,85),
(193,0x01,'Rau trụng',0.00,85),
(194,0x01,'Rau sống',0.00,86),
(195,0x01,'Rau trụng',0.00,86),
(196,0x01,'Để sa tế trong tô',0.00,84),
(197,0x01,'Để sa tế riêng',0.00,84),
(198,0x01,'Không lấy sa tế',0.00,84),
(199,0x01,'Tái sống',0.00,87),
(200,0x01,'Tái chín',0.00,87),
(201,0x01,'Nhiều đá',0.00,88),
(202,0x01,'Ít đá',0.00,88),
(203,0x01,'100% Đường',0.00,89),
(204,0x01,'70% Đường',0.00,89),
(205,0x01,'50% Đường',0.00,89),
(206,0x01,'30% Đường',0.00,89),
(207,0x01,'100% Đá',0.00,90),
(208,0x01,'50% Đá',0.00,90),
(209,0x01,'Không đá (đầy ly) (+5k)',5000.00,90),
(210,0x01,'100% Đá',0.00,92),
(211,0x01,'50% Đá',0.00,92),
(212,0x01,'Trân châu đen (+5k)',5000.00,91),
(213,0x01,'Trân châu trắng (+7k)',7000.00,91),
(214,0x01,'Pudding trứng (+5k)',5000.00,91),
(215,0x01,'Tương ớt',0.00,93),
(216,0x01,'Tương đen',0.00,93),
(217,0x01,'Tương ớt',0.00,94),
(218,0x01,'Tương đen',0.00,94),
(219,0x01,'Tương ớt',0.00,95),
(220,0x01,'Tương cà',0.00,95),
(221,0x01,'Phô mai',0.00,96),
(222,0x01,'Xí muội',0.00,96),
(223,0x01,'Hủ tiếu dai',0.00,97),
(224,0x01,'Hủ tiếu mềm',0.00,97),
(225,0x01,'Mì tươi',0.00,97),
(226,0x01,'Hủ tiếu dai',0.00,99),
(227,0x01,'Hủ tiếu mềm',0.00,99),
(228,0x01,'Ăn nước',0.00,98),
(229,0x01,'Ăn khô (kèm chén súp)',0.00,98),
(230,0x01,'Có hành hẹ',0.00,100),
(231,0x01,'Không hành hẹ',0.00,100),
(232,0x01,'Sốt dầu hào',0.00,101),
(233,0x01,'Sốt tương đen',0.00,101),
(234,0x01,'Bò BBQ',0.00,102),
(235,0x01,'Gà nướng nấm',0.00,102),
(236,0x01,'Hải sản',0.00,102),
(237,0x01,'Xúc xích',0.00,103),
(238,0x01,'Thập cẩm',0.00,103),
(239,0x01,'Phô mai',0.00,103),
(240,0x01,'Sốt Ceasar',0.00,104),
(241,0x01,'Sốt dầu giấm',0.00,104),
(242,0x01,'Không cay',0.00,105),
(243,0x01,'Cay vừa',0.00,105),
(244,0x01,'Lấy 2 ly đá',0.00,106),
(245,0x01,'Lấy 4 ly đá',0.00,106),
(246,0x01,'Không lấy ly',0.00,106),
(247,0x01,'Đùi gà góc tư (+5k)',5000.00,107),
(248,0x01,'Cánh gà',0.00,107),
(249,0x01,'Ức gà',0.00,107),
(250,0x01,'Nước mắm gừng',0.00,108),
(251,0x01,'Tương ớt',0.00,108),
(252,0x01,'Nước tương',0.00,108),
(253,0x01,'Lấy tương ớt',0.00,109),
(254,0x01,'Không lấy',0.00,109),
(255,0x01,'Lấy canh rong biển',0.00,110),
(256,0x01,'Không lấy canh',0.00,110),
(257,0x01,'Bò chín kỹ',0.00,111),
(258,0x01,'Bò vừa chín tới',0.00,111),
(259,0x01,'Lấy muỗng đũa',0.00,112),
(260,0x01,'Không lấy',0.00,112),
(261,0x01,'Lấy muỗng',0.00,67),
(262,0x01,'Không lấy muỗng',0.00,67),
(263,0x00,'Canh chua',30000.00,2),
(264,0x00,'Có',0.00,113),
(265,0x00,'Không',0.00,113);
/*!40000 ALTER TABLE `menu_options` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `restaurant_restaurant_type` (
  `restaurant_id` bigint(20) NOT NULL,
  `restaurant_type_id` bigint(20) NOT NULL,
  KEY `FKk8nnaexf7lk4in1b1mh0h8m1s` (`restaurant_type_id`),
  KEY `FK55pw9pp0nij9ntfjuscapj3wx` (`restaurant_id`),
  CONSTRAINT `FK55pw9pp0nij9ntfjuscapj3wx` FOREIGN KEY (`restaurant_id`) REFERENCES `restaurants` (`id`),
  CONSTRAINT `FKk8nnaexf7lk4in1b1mh0h8m1s` FOREIGN KEY (`restaurant_type_id`) REFERENCES `restaurant_types` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `restaurant_restaurant_type` WRITE;
/*!40000 ALTER TABLE `restaurant_restaurant_type` DISABLE KEYS */;
INSERT INTO `restaurant_restaurant_type` VALUES
(1,1),
(2,1),
(2,5),
(3,4),
(3,2),
(4,3),
(4,5),
(5,2),
(5,4),
(6,1),
(7,1),
(8,3),
(9,4),
(9,2),
(10,1),
(10,2),
(11,1),
(12,3),
(12,5),
(13,1),
(14,4),
(14,2),
(15,1),
(15,3);
/*!40000 ALTER TABLE `restaurant_restaurant_type` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `restaurant_types` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `display_order` int(11) NOT NULL,
  `image` varchar(255) DEFAULT NULL,
  `name` varchar(255) DEFAULT NULL,
  `slug` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_restaurant_type_slug` (`slug`)
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `restaurant_types` WRITE;
/*!40000 ALTER TABLE `restaurant_types` DISABLE KEYS */;
INSERT INTO `restaurant_types` VALUES
(1,1,'https://res.cloudinary.com/durzk8qz6/image/upload/v1769171490/restaurantType/ec3932dc-6801-44fe-a85f-26e5fa1f3636.jpg','Món Việt','mon-viet'),
(2,2,'https://res.cloudinary.com/durzk8qz6/image/upload/v1771070863/dunchzaospo2xexyfsei.jpg','Món Âu','mon-au'),
(3,3,'https://res.cloudinary.com/durzk8qz6/image/upload/v1769171756/restaurantType/6d371a05-6b8f-4905-b3ef-0e1f0f8195f9.webp','Gà Rán','ga-ran'),
(4,4,'https://res.cloudinary.com/durzk8qz6/image/upload/v1769171630/restaurantType/993e3c5b-357d-4437-ad86-e263d63bcf0f.jpg','Pizza','pizza'),
(5,5,'https://res.cloudinary.com/durzk8qz6/image/upload/v1769171688/restaurantType/d8569c2e-c443-4b06-8ced-8b87ad19fe33.jpg','Ăn Vặt','an-vat');
/*!40000 ALTER TABLE `restaurant_types` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `restaurants` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `address` text DEFAULT NULL,
  `avatar_url` varchar(255) DEFAULT NULL,
  `average_rating` decimal(3,2) DEFAULT NULL,
  `commission_rate` decimal(5,2) DEFAULT NULL,
  `contact_phone` varchar(255) DEFAULT NULL,
  `cover_image_url` varchar(255) DEFAULT NULL,
  `description` varchar(255) DEFAULT NULL,
  `five_star_count` int(11) DEFAULT NULL,
  `four_star_count` int(11) DEFAULT NULL,
  `latitude` decimal(10,8) DEFAULT NULL,
  `longitude` decimal(11,8) DEFAULT NULL,
  `name` varchar(255) DEFAULT NULL,
  `one_star_count` int(11) DEFAULT NULL,
  `owner_id` bigint(20) DEFAULT NULL,
  `schedule` text DEFAULT NULL,
  `slug` varchar(255) DEFAULT NULL,
  `status` varchar(255) DEFAULT NULL,
  `three_star_count` int(11) DEFAULT NULL,
  `two_star_count` int(11) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKbqfy5owwx6allqo3q7sfjk1il` (`slug`),
  KEY `idx_restaurant_status_location` (`status`,`latitude`,`longitude`)
) ENGINE=InnoDB AUTO_INCREMENT=16 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `restaurants` WRITE;
/*!40000 ALTER TABLE `restaurants` DISABLE KEYS */;
INSERT INTO `restaurants` VALUES
(1,'Canteen B4, KTX Khu B ĐHQG, Đông Hòa, Dĩ Ann','https://res.cloudinary.com/durzk8qz6/image/upload/v1769155806/restaurant/C%C6%A1m%20T%E1%BA%A5m%20B4/8b8ac8a0-f359-4713-8a0e-2a87fe7334c7.webp',3.25,10.00,'09012345678','https://res.cloudinary.com/durzk8qz6/image/upload/v1769169900/restaurant/C%C6%A1m%20T%E1%BA%A5m%20B4/8f534a89-6ef1-46ae-b393-f96cac8812ef.jpg','Cơm trưa sinh viên, cơm tấm sườn bì chảa',0,3,10.88259550,106.78127182,'Cơm Tấm B4',1,1,'06:00 - 20:00','com-tam-b4','OPEN',0,0),
(2,'Tòa D5, KTX Khu B, Dĩ An, Bình Dương','https://res.cloudinary.com/durzk8qz6/image/upload/v1769156520/restaurant/B%C3%BAn%20%C4%91%E1%BA%ADu%20m%E1%BA%AFm%20t%C3%B4m%20chu%E1%BA%A9n%20b%E1%BB%8B%20H%C3%A0%20N%E1%BB%99i/e086576d-6a43-45a9-9d85-665033ec8e25.jpg',4.00,12.00,'0902345678','https://res.cloudinary.com/durzk8qz6/image/upload/v1769169984/restaurant/B%C3%BAn%20%C4%90%E1%BA%ADu%20M%E1%BA%AFm%20T%C3%B4m%20C%C3%B4%20Hai/b6b7a03d-4206-4c50-8474-daf8791d79a0.jpg','Bún đậu mắm tôm chuẩn vị Hà Nội',0,1,10.88410000,106.78120000,'Bún Đậu Mắm Tôm Cô Hai',0,2,'09:00 - 21:00','bun-dau-co-hai','OPEN',0,0),
(3,'Đường Tạ Quang Bửu, Làng Đại Học','https://res.cloudinary.com/durzk8qz6/image/upload/v1769156435/restaurant/Pizza%20phong%20c%C3%A1ch%20%C3%9D%20n%C6%B0%E1%BB%9Bng%20c%E1%BB%A7i/8903010e-4360-4ccf-9611-053ff4c9ecd9.jpg',4.80,15.00,'0903456789','https://res.cloudinary.com/durzk8qz6/image/upload/v1769170070/restaurant/Pizza%20Sinh%20Vi%C3%AAn/819b47af-ff26-46ca-9535-add6af123c89.jpg','Pizza phong cách Ý nướng củi',200,10,10.88250000,106.78200000,'Pizza Sinh Viên',1,3,'10:00 - 22:00','pizza-sinh-vien','OPEN',3,0),
(4,'Tòa D2, KTX Khu B','https://res.cloudinary.com/durzk8qz6/image/upload/v1769156613/restaurant/G%C3%A0%20r%C3%A1n%20gi%C3%B2n%20tan%2C%20s%E1%BB%91t%20cay%20%C4%91%E1%BA%B7c%20bi%E1%BB%87t/30bcaaf2-4b5c-4582-bc24-46eda6bee44c.jpg',4.00,10.00,'0904567890','https://res.cloudinary.com/durzk8qz6/image/upload/v1769170122/restaurant/G%C3%A0%20R%C3%A1n%20KTX/4a515365-aa45-45ee-b675-c3f1caed283a.jpg','Gà rán giòn tan, sốt cay đặc biệt',50,40,10.88500000,106.77950000,'Gà Rán KTX',10,4,'08:00 - 22:00','ga-ran-ktx','CLOSED',15,5),
(5,'Cổng chính KTX Khu B','https://res.cloudinary.com/durzk8qz6/image/upload/v1769156701/restaurant/B%C3%BÒ%20b%C3%ADt%20t%E1%BA%BFt%2C%20m%E1%BB%B3%20%C3%Ý%20s%E1%BB%91t%20b%C3%B2%20b%E1%BA%B1m/d2143758-e0be-4067-b2e9-a90e8f0d81fa.avif',4.50,12.00,'0905678901','https://res.cloudinary.com/durzk8qz6/image/upload/v1769170150/restaurant/Bistro%20%C3%82u%20L%E1%BA%A1c/b87111ce-7b44-4099-8273-36e2c2a8bde6.jpg','Bò bít tết, mỳ ý sốt bò bằm',1,1,10.88150000,106.78300000,'Bistro Âu Lạc',0,5,'[{\"day\":\"Thứ 2\",\"isOpen\":true,\"shifts\":[{\"open\":\"10:00\",\"close\":\"21:30\"}]},{\"day\":\"Thứ 3\",\"isOpen\":true,\"shifts\":[{\"open\":\"10:00\",\"close\":\"21:30\"}]},{\"day\":\"Thứ 4\",\"isOpen\":true,\"shifts\":[{\"open\":\"10:00\",\"close\":\"21:30\"}]},{\"day\":\"Thứ 5\",\"isOpen\":true,\"shifts\":[{\"open\":\"10:00\",\"close\":\"21:30\"}]},{\"day\":\"Thứ 6\",\"isOpen\":true,\"shifts\":[{\"open\":\"10:00\",\"close\":\"21:30\"}]},{\"day\":\"Thứ 7\",\"isOpen\":true,\"shifts\":[{\"open\":\"10:00\",\"close\":\"20:00\"}]},{\"day\":\"Chủ Nhật\",\"isOpen\":false,\"shifts\":[{\"open\":\"10:00\",\"close\":\"20:00\"}]}]','bistro-au-lac','OPEN',0,0),
(6,'Chợ Đêm Làng Đại Học','https://res.cloudinary.com/durzk8qz6/image/upload/v1769156809/restaurant/Ph%E1%BB%9F%20b%C3%B2%20t%C3%A1i%20n%E1%BA%A1m%20g%E1%BA%A7u%20g%C3%A2n/fd52b392-3b10-4967-b7c2-286ebd51cdf9.png',4.30,10.00,'0906789012','https://res.cloudinary.com/durzk8qz6/image/upload/v1769170282/restaurant/Ph%E1%BB%9F%20B%C3%B2%20Gia%20Truy%E1%BB%81n%2024h/06d92e7a-e509-4696-960e-24368e0354da.jpg','Phở bò tái nạm gầu gân',70,25,10.88000000,106.78400000,'Phở Bò Gia Truyền 24h',4,6,'05:30 - 23:00','pho-bo-gia-truyen-24h','OPEN',8,1),
(7,'Canteen B3, KTX Khu B','https://res.cloudinary.com/durzk8qz6/image/upload/v1769156862/restaurant/C%C6%A1m%20ph%E1%BA%A7n%20t%E1%BB%B1%20ch%E1%BB%8Dn%2C%20canh%20chua%20c%C3%A1%20kho/fae10c96-ac25-4967-8d4b-5c201c697323.jpg',4.10,10.00,'0907890123','https://res.cloudinary.com/durzk8qz6/image/upload/v1769170317/restaurant/C%C6%A1m%20M%E1%BA%B9%20N%E1%BA%A5u%20B3/f5a38186-a304-4588-aa12-eabe68211835.jpg','Cơm phần tự chọn, canh chua cá kho',60,30,10.88350000,106.78010000,'Cơm Mẹ Nấu B3',8,7,'06:00 - 19:30','com-me-nau-b3','OPEN',12,4),
(8,'Khu dịch vụ công cộng KTX B','https://res.cloudinary.com/durzk8qz6/image/upload/v1769170501/restaurant/G%C3%A0%20R%C3%A1n%20Oppa/d1db89be-e12f-4906-87f8-2c782c12f72c.png',4.70,15.00,'0908901234','https://res.cloudinary.com/durzk8qz6/image/upload/v1769161128/restaurant/G%C3%A0%20R%C3%A1n%20Oppa/429928d8-0d06-4d03-94f9-9973511bc817.jpg','Gà rán sốt phô mai Hàn Quốc',120,15,10.88450000,106.78150000,'Gà Rán Oppa',2,8,'09:00 - 22:00','ga-ran-oppa','OPEN',4,1),
(9,'Khu phố ăn uống, đường vành đai KTX','https://res.cloudinary.com/durzk8qz6/image/upload/v1769171011/restaurant/The%20Pizza%20House/b90bd773-0af3-4b10-aab9-f9dea41c296d.webp',4.40,12.00,'0909012345','https://res.cloudinary.com/durzk8qz6/image/upload/v1769161541/restaurant/The%20Pizza%20House/14cc99a0-29ea-488f-8354-8aabf1574ce2.jpg','Pizza hải sản, Pizza xúc xích',85,20,10.87950000,106.78500000,'The Pizza House',5,9,'10:00 - 22:00','the-pizza-house','OPEN',6,2),
(10,'Cổng sau KTX Khu B (hướng hồ đá)','https://res.cloudinary.com/durzk8qz6/image/upload/v1769157062/restaurant/B%C3%A1nh%20m%C3%AC%20ch%E1%BA%A3o%20full%20topping%2C%20b%C3%B2%20n%C3%A9/83f7c114-1225-4b6d-abf3-2c3f027c5605.webp',4.20,10.00,'0910123456','https://res.cloudinary.com/durzk8qz6/image/upload/v1769171119/restaurant/B%C3%A1nh%20M%C3%AC%20Ch%E1%BA%A3o%203%20Ngon/8dd31467-3882-4c44-bb14-dc51504bc814.jpg','Bánh mì chảo full topping, bò né',55,20,10.88600000,106.77850000,'Bánh Mì Chảo 3 Ngon',3,10,'[{\"day\":\"Thứ 2\",\"isOpen\":true,\"shifts\":[{\"open\":\"08:00\",\"close\":\"23:00\"}]},{\"day\":\"Thứ 3\",\"isOpen\":true,\"shifts\":[{\"open\":\"08:00\",\"close\":\"22:00\"}]},{\"day\":\"Thứ 4\",\"isOpen\":true,\"shifts\":[{\"open\":\"08:00\",\"close\":\"22:00\"}]},{\"day\":\"Thứ 5\",\"isOpen\":true,\"shifts\":[{\"open\":\"08:00\",\"close\":\"22:00\"}]},{\"day\":\"Thứ 6\",\"isOpen\":true,\"shifts\":[{\"open\":\"08:00\",\"close\":\"23:00\"}]},{\"day\":\"Thứ 7\",\"isOpen\":true,\"shifts\":[{\"open\":\"09:00\",\"close\":\"23:00\"}]},{\"day\":\"Chủ Nhật\",\"isOpen\":false,\"shifts\":[]}]','banh-mi-chao-3-ngon','CLOSED',10,3),
(11,'Khu B mở rộng, tòa E','https://res.cloudinary.com/durzk8qz6/image/upload/v1769157116/restaurant/B%C3%BAn%20b%C3%B2%20Hu%E1%BA%BF%2C%20m%E1%BB%B3%20qu%E1%BA%A3ng/315e3b0b-3afb-487c-808b-a2d40fa704b9.jpg',4.50,10.00,'0911234567','https://res.cloudinary.com/durzk8qz6/image/upload/v1769171186/restaurant/B%C3%BAn%20B%C3%B2%20Hu%E1%BA%BF%20O%20N%E1%BB%9F/2651dd52-5c2d-47a4-a4fa-1fb8338cc69d.jpg','Bún bò Huế, mỳ quảng',95,15,10.88200000,106.77900000,'Bún Bò Huế O Nở',4,11,'06:00 - 21:00','bun-bo-hue-o-no','OPEN',7,2),
(12,'Tòa E1, KTX Khu B','https://res.cloudinary.com/durzk8qz6/image/upload/v1769157199/restaurant/Tr%C3%A0%20s%E1%BB%AFa%20tr%C3%A2n%20ch%C3%A2u%2C%20g%C3%A0%20l%E1%BA%AFc%20ph%C3%B4%20mai/34d3ae14-1247-485c-9cf1-6e101a3e2ce2.webp',4.30,15.00,'0912345678','https://res.cloudinary.com/durzk8qz6/image/upload/v1769171263/restaurant/%C4%82n%20V%E1%BA%B7t%20E1/93bbc325-4e64-4433-ba79-c98357f22ee0.jpg','Trà sữa trân châu, gà lắc phô mai',75,25,10.88700000,106.78050000,'Ăn Vặt E1',6,12,'09:00 - 23:00','an-vat-e1','OPEN',9,3),
(13,'Gần trạm xe buýt KTX B','https://res.cloudinary.com/durzk8qz6/image/upload/v1769157244/restaurant/H%E1%BB%A7%20ti%E1%BA%BFu%20g%C3%B5%2C%20m%C3%AC%20g%C3%B5/f45378fd-3a8e-45de-9a1a-ccc0a2ca6dfe.jpg',4.10,10.00,'0913456789','https://res.cloudinary.com/durzk8qz6/image/upload/v1769171312/restaurant/H%E1%BB%A7%20Ti%E1%BA%BFu%20M%C3%AC%20%C4%90%C3%AAm/71afaa87-c2b2-4c20-bb6c-2a5e0e313406.jpg','Hủ tiếu gõ, mì gõ',65,35,10.87800000,106.78600000,'Hủ Tiếu Mì Đêm',10,13,'16:00 - 02:00','hu-tieu-mi-dem','OPEN',15,5),
(14,'Đường Nguyễn Du, Dĩ An (gần KTX)','https://res.cloudinary.com/durzk8qz6/image/upload/v1769157293/restaurant/Big%20Size%20Pizza/cb25573a-950c-4d71-b091-e03951549628.jpg',4.60,12.00,'0914567890','https://res.cloudinary.com/durzk8qz6/image/upload/v1769171359/restaurant/Big%20Size%20Pizza/999078d7-066e-4153-a67e-884510f780bc.jpg','Pizza size khổng lồ',110,12,10.88800000,106.77700000,'Big Size Pizza',2,14,'11:00 - 22:00','big-size-pizza','OPEN',5,1),
(15,'Ngã 3 621','https://res.cloudinary.com/durzk8qz6/image/upload/v1769157337/restaurant/C%C6%A1m%20g%C3%A0%20x%E1%BB%91i%20m%E1%BB%A1%2C%20c%C6%A1m%20rang%20d%C6%B0a%20b%C3%B2/09d16d69-9c9d-4608-9021-304cf2461dee.jpg',4.00,10.00,'0915678901','https://res.cloudinary.com/durzk8qz6/image/upload/v1769171393/restaurant/C%C6%A1m%20G%C3%A0%20X%E1%BB%91i%20M%E1%BB%A1%20123/b86ce191-5639-4939-8592-c0e3222df426.jpg','Cơm gà xối mỡ, cơm rang dưa bò',40,30,10.87600000,106.78800000,'Cơm Gà Xối Mỡ 123',8,15,'09:00 - 21:00','com-ga-xoi-mo-123','OPEN',12,6);
/*!40000 ALTER TABLE `restaurants` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `reviews` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `comment` text DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `customer_id` bigint(20) DEFAULT NULL,
  `order_id` bigint(20) DEFAULT NULL,
  `rating` int(11) DEFAULT NULL,
  `reply` text DEFAULT NULL,
  `review_target` varchar(255) DEFAULT NULL,
  `target_name` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `reviews` WRITE;
/*!40000 ALTER TABLE `reviews` DISABLE KEYS */;
/*!40000 ALTER TABLE `reviews` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `stock_reservation_items` (
  `quantity` int(11) NOT NULL,
  `dish_id` bigint(20) NOT NULL,
  `order_id` bigint(20) NOT NULL,
  PRIMARY KEY (`dish_id`,`order_id`),
  KEY `FK679erf3wtvq7w2vl3iro2p38c` (`order_id`),
  CONSTRAINT `FK679erf3wtvq7w2vl3iro2p38c` FOREIGN KEY (`order_id`) REFERENCES `stock_reservations` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `stock_reservation_items` WRITE;
/*!40000 ALTER TABLE `stock_reservation_items` DISABLE KEYS */;
INSERT INTO `stock_reservation_items` VALUES
(1,27,57);
/*!40000 ALTER TABLE `stock_reservation_items` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `stock_reservations` (
  `created_at` datetime(6) DEFAULT NULL,
  `order_id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) DEFAULT NULL,
  `version` bigint(20) DEFAULT NULL,
  `state` varchar(20) NOT NULL,
  `fingerprint` varchar(64) DEFAULT NULL,
  PRIMARY KEY (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `stock_reservations` WRITE;
/*!40000 ALTER TABLE `stock_reservations` DISABLE KEYS */;
INSERT INTO `stock_reservations` VALUES
('2026-11-05 14:20:40.008687',57,5,2,'RELEASED','955207f5abf4c4d5e022f29d324be514fc82620e2f453cb509b2715346b79ae7');
/*!40000 ALTER TABLE `stock_reservations` ENABLE KEYS */;
UNLOCK TABLES;

CREATE DATABASE /*!32312 IF NOT EXISTS*/ `eatzy_order_db` /*!40100 DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_uca1400_ai_ci */;

USE `eatzy_order_db`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `flyway_schema_history` (
  `installed_rank` int(11) NOT NULL,
  `version` varchar(50) DEFAULT NULL,
  `description` varchar(200) NOT NULL,
  `type` varchar(20) NOT NULL,
  `script` varchar(1000) NOT NULL,
  `checksum` int(11) DEFAULT NULL,
  `installed_by` varchar(100) NOT NULL,
  `installed_on` timestamp NOT NULL DEFAULT current_timestamp(),
  `execution_time` int(11) NOT NULL,
  `success` tinyint(1) NOT NULL,
  PRIMARY KEY (`installed_rank`),
  KEY `flyway_schema_history_s_idx` (`success`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `flyway_schema_history` WRITE;
/*!40000 ALTER TABLE `flyway_schema_history` DISABLE KEYS */;
INSERT INTO `flyway_schema_history` VALUES
(1,'1','Owner-approved legacy adoption after restored-copy verification','BASELINE','Owner-approved legacy adoption after restored-copy verification',NULL,'root','2026-11-02 16:00:43',0,1),
(2,'2','order read indexes','SQL','V2__order_read_indexes.sql',-662980760,'root','2026-11-02 16:00:43',39,1);
/*!40000 ALTER TABLE `flyway_schema_history` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `order_earnings_summary` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `delivery_fee` decimal(10,2) DEFAULT NULL,
  `driver_commission_amount` decimal(10,2) DEFAULT NULL,
  `driver_commission_rate` decimal(5,2) DEFAULT NULL,
  `driver_id` bigint(20) DEFAULT NULL,
  `driver_net_earning` decimal(10,2) DEFAULT NULL,
  `order_subtotal` decimal(10,2) DEFAULT NULL,
  `platform_total_earning` decimal(10,2) DEFAULT NULL,
  `platform_voucher_cost` decimal(10,2) DEFAULT NULL,
  `recorded_at` datetime(6) DEFAULT NULL,
  `restaurant_commission_amount` decimal(10,2) DEFAULT NULL,
  `restaurant_commission_rate` decimal(5,2) DEFAULT NULL,
  `restaurant_id` bigint(20) DEFAULT NULL,
  `restaurant_net_earning` decimal(10,2) DEFAULT NULL,
  `order_id` bigint(20) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKoxkymacnv49sgovjqpo88hy2p` (`order_id`),
  CONSTRAINT `FKce1it8cnckqgaymx28ypp52aw` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=7 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `order_earnings_summary` WRITE;
/*!40000 ALTER TABLE `order_earnings_summary` DISABLE KEYS */;
INSERT INTO `order_earnings_summary` VALUES
(1,21205.00,3180.75,0.15,17,18024.25,170000.00,37180.75,0.00,'2026-04-08 15:56:14.179643',34000.00,0.20,5,136000.00,15),
(2,21205.00,3180.75,0.15,17,18024.25,170000.00,37180.75,0.00,'2026-04-08 16:34:31.724869',34000.00,0.20,5,136000.00,16),
(3,21205.00,3180.75,0.15,17,18024.25,170000.00,37180.75,0.00,'2026-04-08 16:42:36.539263',34000.00,0.20,5,136000.00,17),
(4,21205.00,3180.75,0.15,17,18024.25,170000.00,37180.75,0.00,'2026-04-10 00:33:08.364078',34000.00,0.20,5,136000.00,19),
(5,21205.00,3180.75,0.15,17,18024.25,170000.00,37180.75,0.00,'2026-04-10 00:38:18.575383',34000.00,0.20,5,136000.00,20),
(6,21205.00,3180.75,0.15,17,18024.25,170000.00,37180.75,0.00,'2026-04-13 14:08:56.918295',34000.00,0.20,5,136000.00,35);
/*!40000 ALTER TABLE `order_earnings_summary` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `order_item_options` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `menu_option_id` bigint(20) DEFAULT NULL,
  `option_name` varchar(255) DEFAULT NULL,
  `price_at_purchase` decimal(10,2) DEFAULT NULL,
  `order_item_id` bigint(20) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKoxx4p9r1asmwop4wuynr6t0g6` (`order_item_id`),
  CONSTRAINT `FKoxx4p9r1asmwop4wuynr6t0g6` FOREIGN KEY (`order_item_id`) REFERENCES `order_items` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=115 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `order_item_options` WRITE;
/*!40000 ALTER TABLE `order_item_options` DISABLE KEYS */;
INSERT INTO `order_item_options` VALUES
(5,94,'Rare (TÃ¡i)',0.00,3),
(6,98,'Sá»‘t tiÃªu Ä‘en',0.00,3),
(7,94,'Rare (TÃ¡i)',0.00,4),
(8,98,'Sá»‘t tiÃªu Ä‘en',0.00,4),
(9,94,'Rare (TÃ¡i)',0.00,5),
(10,98,'Sá»‘t tiÃªu Ä‘en',0.00,5),
(11,94,'Rare (TÃ¡i)',0.00,6),
(12,98,'Sá»‘t tiÃªu Ä‘en',0.00,6),
(13,94,'Rare (TÃ¡i)',0.00,7),
(14,98,'Sá»‘t tiÃªu Ä‘en',0.00,7),
(15,94,'Rare (TÃ¡i)',0.00,8),
(16,98,'Sá»‘t tiÃªu Ä‘en',0.00,8),
(17,94,'Rare (TÃ¡i)',0.00,9),
(18,98,'Sá»‘t tiÃªu Ä‘en',0.00,9),
(19,94,'Rare (TÃ¡i)',0.00,10),
(20,98,'Sá»‘t tiÃªu Ä‘en',0.00,10),
(21,94,'Rare (TÃ¡i)',0.00,11),
(22,98,'Sá»‘t tiÃªu Ä‘en',0.00,11),
(23,94,'Rare (TÃ¡i)',0.00,12),
(24,98,'Sá»‘t tiÃªu Ä‘en',0.00,12),
(25,94,'Rare (TÃ¡i)',0.00,13),
(26,98,'Sá»‘t tiÃªu Ä‘en',0.00,13),
(27,94,'Rare (TÃ¡i)',0.00,14),
(28,98,'Sá»‘t tiÃªu Ä‘en',0.00,14),
(29,94,'Rare (TÃ¡i)',0.00,15),
(30,98,'Sá»‘t tiÃªu Ä‘en',0.00,15),
(31,94,'Rare (TÃ¡i)',0.00,16),
(32,98,'Sá»‘t tiÃªu Ä‘en',0.00,16),
(33,94,'Rare (TÃ¡i)',0.00,17),
(34,98,'Sá»‘t tiÃªu Ä‘en',0.00,17),
(35,94,'Rare (TÃ¡i)',0.00,18),
(36,98,'Sá»‘t tiÃªu Ä‘en',0.00,18),
(37,94,'Rare (TÃ¡i)',0.00,19),
(38,98,'Sá»‘t tiÃªu Ä‘en',0.00,19),
(39,94,'Rare (TÃ¡i)',0.00,20),
(40,98,'Sá»‘t tiÃªu Ä‘en',0.00,20),
(41,94,'Rare (TÃ¡i)',0.00,21),
(42,98,'Sá»‘t tiÃªu Ä‘en',0.00,21),
(43,94,'Rare (TÃ¡i)',0.00,22),
(44,98,'Sá»‘t tiÃªu Ä‘en',0.00,22),
(45,94,'Rare (TÃ¡i)',0.00,23),
(46,98,'Sá»‘t tiÃªu Ä‘en',0.00,23),
(47,94,'Rare (TÃ¡i)',0.00,24),
(48,98,'Sá»‘t tiÃªu Ä‘en',0.00,24),
(49,94,'Rare (TÃ¡i)',0.00,25),
(50,98,'Sá»‘t tiÃªu Ä‘en',0.00,25),
(51,94,'Rare (TÃ¡i)',0.00,26),
(52,98,'Sá»‘t tiÃªu Ä‘en',0.00,26),
(53,94,'Rare (TÃ¡i)',0.00,27),
(54,98,'Sá»‘t tiÃªu Ä‘en',0.00,27),
(57,94,'Rare (TÃ¡i)',0.00,29),
(58,98,'Sá»‘t tiÃªu Ä‘en',0.00,29),
(59,94,'Rare (TÃ¡i)',0.00,30),
(60,98,'Sá»‘t tiÃªu Ä‘en',0.00,30),
(61,94,'Rare (TÃ¡i)',0.00,31),
(62,98,'Sá»‘t tiÃªu Ä‘en',0.00,31),
(63,94,'Rare (TÃ¡i)',0.00,32),
(64,98,'Sá»‘t tiÃªu Ä‘en',0.00,32),
(65,94,'Rare (TÃ¡i)',0.00,33),
(66,98,'Sá»‘t tiÃªu Ä‘en',0.00,33),
(67,94,'Rare (TÃ¡i)',0.00,34),
(68,98,'Sá»‘t tiÃªu Ä‘en',0.00,34),
(69,94,'Rare (TÃ¡i)',0.00,35),
(70,98,'Sá»‘t tiÃªu Ä‘en',0.00,35),
(71,94,'Rare (TÃ¡i)',0.00,36),
(72,98,'Sá»‘t tiÃªu Ä‘en',0.00,36),
(73,94,'Rare (TÃ¡i)',0.00,37),
(74,98,'Sá»‘t tiÃªu Ä‘en',0.00,37),
(75,94,'Rare (TÃ¡i)',0.00,38),
(76,98,'Sá»‘t tiÃªu Ä‘en',0.00,38),
(79,94,'Rare (TÃ¡i)',0.00,40),
(80,98,'Sá»‘t tiÃªu Ä‘en',0.00,40),
(81,94,'Rare (TÃ¡i)',0.00,41),
(82,98,'Sá»‘t tiÃªu Ä‘en',0.00,41),
(83,94,'Rare (TÃ¡i)',0.00,42),
(84,98,'Sá»‘t tiÃªu Ä‘en',0.00,42),
(85,94,'Rare (TÃ¡i)',0.00,43),
(86,98,'Sá»‘t tiÃªu Ä‘en',0.00,43),
(87,94,'Rare (TÃ¡i)',0.00,44),
(88,98,'Sá»‘t tiÃªu Ä‘en',0.00,44),
(89,94,'Rare (TÃ¡i)',0.00,45),
(90,98,'Sá»‘t tiÃªu Ä‘en',0.00,45),
(91,94,'Rare (TÃ¡i)',0.00,46),
(92,98,'Sá»‘t tiÃªu Ä‘en',0.00,46),
(93,94,'Rare (TÃ¡i)',0.00,47),
(94,98,'Sá»‘t tiÃªu Ä‘en',0.00,47),
(95,94,'Rare (TÃ¡i)',0.00,48),
(96,98,'Sá»‘t tiÃªu Ä‘en',0.00,48),
(97,94,'Rare (TÃ¡i)',0.00,49),
(98,98,'Sá»‘t tiÃªu Ä‘en',0.00,49),
(99,94,'Rare (TÃ¡i)',0.00,50),
(100,98,'Sá»‘t tiÃªu Ä‘en',0.00,50),
(101,94,'Rare (TÃ¡i)',0.00,51),
(102,98,'Sá»‘t tiÃªu Ä‘en',0.00,51),
(103,94,'Rare (TÃ¡i)',0.00,52),
(104,98,'Sá»‘t tiÃªu Ä‘en',0.00,52),
(105,94,'Rare (Tái)',0.00,53),
(106,98,'Sốt tiêu đen',0.00,53),
(107,94,'Rare (Tái)',0.00,54),
(108,98,'Sốt tiêu đen',0.00,54),
(109,94,'Rare (Tái)',0.00,55),
(110,98,'Sốt tiêu đen',0.00,55),
(111,94,'Rare (Tái)',0.00,56),
(112,98,'Sốt tiêu đen',0.00,56),
(113,94,'Rare (Tái)',0.00,57),
(114,98,'Sốt tiêu đen',0.00,57);
/*!40000 ALTER TABLE `order_item_options` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `order_items` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `dish_id` bigint(20) DEFAULT NULL,
  `price_at_purchase` decimal(10,2) DEFAULT NULL,
  `quantity` int(11) DEFAULT NULL,
  `order_id` bigint(20) DEFAULT NULL,
  `unit_price_snapshot` decimal(10,2) DEFAULT NULL,
  `dish_name_snapshot` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKbioxgbv59vetrxe0ejfubep1w` (`order_id`),
  CONSTRAINT `FKbioxgbv59vetrxe0ejfubep1w` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=58 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `order_items` WRITE;
/*!40000 ALTER TABLE `order_items` DISABLE KEYS */;
INSERT INTO `order_items` VALUES
(3,27,170000.00,2,3,NULL,NULL),
(4,27,170000.00,2,4,NULL,NULL),
(5,27,170000.00,2,5,NULL,NULL),
(6,27,170000.00,2,6,NULL,NULL),
(7,27,170000.00,2,7,NULL,NULL),
(8,27,170000.00,2,8,NULL,NULL),
(9,27,170000.00,2,9,NULL,NULL),
(10,27,170000.00,2,10,NULL,NULL),
(11,27,170000.00,2,11,NULL,NULL),
(12,27,170000.00,2,12,NULL,NULL),
(13,27,170000.00,2,13,NULL,NULL),
(14,27,170000.00,2,14,NULL,NULL),
(15,27,170000.00,2,15,NULL,NULL),
(16,27,170000.00,2,16,NULL,NULL),
(17,27,170000.00,2,17,NULL,NULL),
(18,27,170000.00,2,18,NULL,NULL),
(19,27,170000.00,2,19,NULL,NULL),
(20,27,170000.00,2,20,NULL,NULL),
(21,27,170000.00,2,21,NULL,NULL),
(22,27,170000.00,2,22,NULL,NULL),
(23,27,170000.00,2,23,NULL,NULL),
(24,27,170000.00,2,24,NULL,NULL),
(25,27,170000.00,2,25,NULL,NULL),
(26,27,170000.00,2,26,NULL,NULL),
(27,27,170000.00,2,27,NULL,NULL),
(29,27,170000.00,2,29,NULL,NULL),
(30,27,170000.00,2,30,NULL,NULL),
(31,27,170000.00,2,31,NULL,NULL),
(32,27,170000.00,2,32,NULL,NULL),
(33,27,170000.00,2,33,NULL,NULL),
(34,27,170000.00,2,34,NULL,NULL),
(35,27,170000.00,2,35,NULL,NULL),
(36,27,170000.00,2,36,NULL,NULL),
(37,27,170000.00,2,37,NULL,NULL),
(38,27,170000.00,2,38,NULL,NULL),
(40,27,170000.00,2,40,NULL,NULL),
(41,27,170000.00,2,41,NULL,NULL),
(42,27,170000.00,2,42,NULL,NULL),
(43,27,170000.00,2,43,NULL,NULL),
(44,27,170000.00,2,44,NULL,NULL),
(45,27,170000.00,2,45,NULL,NULL),
(46,27,170000.00,2,46,NULL,NULL),
(47,27,170000.00,2,47,NULL,NULL),
(48,27,170000.00,2,48,NULL,NULL),
(49,27,170000.00,2,49,NULL,NULL),
(50,27,170000.00,2,50,NULL,NULL),
(51,27,170000.00,2,51,NULL,NULL),
(52,27,170000.00,2,52,NULL,NULL),
(53,27,170000.00,2,53,NULL,NULL),
(54,27,170000.00,2,54,NULL,NULL),
(55,27,170000.00,2,55,NULL,NULL),
(56,27,170000.00,2,56,NULL,NULL),
(57,27,85000.00,1,57,85000.00,'Bò Bít Tết');
/*!40000 ALTER TABLE `order_items` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `order_operations` (
  `attempts` int(11) NOT NULL,
  `next_attempt_at` datetime(6) DEFAULT NULL,
  `order_id` bigint(20) NOT NULL,
  `version` bigint(20) DEFAULT NULL,
  `action` varchar(32) NOT NULL,
  `state` varchar(32) NOT NULL,
  `id` varchar(160) NOT NULL,
  `last_error` varchar(200) DEFAULT NULL,
  `payload` longtext NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_order_operation_due` (`state`,`next_attempt_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `order_operations` WRITE;
/*!40000 ALTER TABLE `order_operations` DISABLE KEYS */;
INSERT INTO `order_operations` VALUES
(1,'2026-11-05 14:42:12.938094',57,2,'CANCEL','COMPLETED','order:57:cancel',NULL,'{\"orderId\":57,\"customerId\":18,\"driverId\":null,\"restaurantId\":5,\"restaurantOwnerId\":5,\"amount\":104051.00,\"method\":\"WALLET\",\"driverEarning\":16193.35,\"restaurantEarning\":68000.00,\"subtotal\":85000.00,\"deliveryFee\":19051.00,\"discountAmount\":0.00,\"voucherIds\":[],\"ipAddress\":null,\"action\":\"CANCEL\",\"stockItems\":[{\"menuOptionIds\":[94,98],\"quantity\":1,\"dishId\":27}]}'),
(12,'2026-11-05 14:44:04.107204',57,24,'INITIATE','SUPERSEDED','order:57:initiate','ServiceUnavailable','{\"orderId\":57,\"customerId\":18,\"driverId\":null,\"restaurantId\":5,\"restaurantOwnerId\":5,\"amount\":104051.0,\"method\":\"WALLET\",\"driverEarning\":16193.35,\"restaurantEarning\":68000.0,\"subtotal\":85000.0,\"deliveryFee\":19051,\"discountAmount\":0,\"voucherIds\":[],\"ipAddress\":\"172.18.0.16\",\"action\":\"INITIATE\",\"stockItems\":[{\"menuOptionIds\":[94,98],\"quantity\":1,\"dishId\":27}]}');
/*!40000 ALTER TABLE `order_operations` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `order_outbox` (
  `attempts` int(11) NOT NULL,
  `published` bit(1) NOT NULL,
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `next_attempt_at` datetime(6) DEFAULT NULL,
  `published_at` datetime(6) DEFAULT NULL,
  `topic` varchar(80) NOT NULL,
  `message_key` varchar(120) DEFAULT NULL,
  `payload_type` varchar(180) NOT NULL,
  `payload` longtext NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_order_outbox_due` (`published`,`next_attempt_at`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `order_outbox` WRITE;
/*!40000 ALTER TABLE `order_outbox` DISABLE KEYS */;
INSERT INTO `order_outbox` VALUES
(1,0x01,1,'2026-11-05 14:20:41.634039','2026-11-05 14:20:13.053465','order-events','order-status-changed','com.eatzy.common.event.OrderStatusChangedEvent','{\"orderId\":50,\"previousStatus\":\"DRIVER_ASSIGNED\",\"newStatus\":\"READY\",\"customerId\":18,\"restaurantId\":5,\"driverId\":33,\"message\":\"Đơn hàng đã sẵn sàng\"}'),
(1,0x01,2,'2026-11-05 14:40:44.346611','2026-11-05 14:40:14.957499','order-events','order-status-changed','com.eatzy.common.event.OrderStatusChangedEvent','{\"orderId\":57,\"previousStatus\":\"REJECTED\",\"newStatus\":\"REJECTED\",\"customerId\":18,\"restaurantId\":5,\"driverId\":null,\"message\":\"Order operation completed\"}');
/*!40000 ALTER TABLE `order_outbox` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `orders` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `assigned_at` datetime(6) DEFAULT NULL,
  `cancellation_reason` text DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `customer_id` bigint(20) DEFAULT NULL,
  `delivered_at` datetime(6) DEFAULT NULL,
  `delivery_address` text DEFAULT NULL,
  `delivery_fee` decimal(10,2) DEFAULT NULL,
  `delivery_latitude` decimal(10,8) DEFAULT NULL,
  `delivery_longitude` decimal(11,8) DEFAULT NULL,
  `discount_amount` decimal(10,2) DEFAULT NULL,
  `driver_id` bigint(20) DEFAULT NULL,
  `order_status` varchar(255) DEFAULT NULL,
  `payment_method` varchar(255) DEFAULT NULL,
  `payment_status` varchar(255) DEFAULT NULL,
  `preparing_at` datetime(6) DEFAULT NULL,
  `restaurant_id` bigint(20) DEFAULT NULL,
  `special_instructions` text DEFAULT NULL,
  `subtotal` decimal(10,2) DEFAULT NULL,
  `total_amount` decimal(10,2) DEFAULT NULL,
  `distance_snapshot` decimal(10,2) DEFAULT NULL,
  `driver_earning_snapshot` decimal(10,2) DEFAULT NULL,
  `restaurant_earning_snapshot` decimal(10,2) DEFAULT NULL,
  `restaurant_owner_id` bigint(20) DEFAULT NULL,
  `version` bigint(20) DEFAULT 0,
  `request_fingerprint` varchar(64) DEFAULT NULL,
  `request_key` varchar(100) DEFAULT NULL,
  `active_operation` varchar(160) DEFAULT NULL,
  `customer_name_snapshot` varchar(255) DEFAULT NULL,
  `customer_phone_snapshot` varchar(255) DEFAULT NULL,
  `payment_url` text DEFAULT NULL,
  `restaurant_name_snapshot` varchar(255) DEFAULT NULL,
  `workflow_status` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_request` (`customer_id`,`request_key`),
  KEY `idx_order_customer_created` (`customer_id`,`created_at`),
  KEY `idx_order_restaurant_status` (`restaurant_id`,`order_status`,`created_at`),
  KEY `idx_order_driver_status` (`driver_id`,`order_status`),
  KEY `idx_order_cleanup` (`order_status`,`created_at`),
  KEY `idx_order_driver_created` (`driver_id`,`created_at`,`id`),
  KEY `idx_order_restaurant_created` (`restaurant_id`,`created_at`,`id`)
) ENGINE=InnoDB AUTO_INCREMENT=58 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `orders` WRITE;
/*!40000 ALTER TABLE `orders` DISABLE KEYS */;
INSERT INTO `orders` VALUES
(3,NULL,'Restaurant did not respond in time','2026-04-03 05:25:17.605140',22,NULL,'Trường ĐH CNTT (UIT)',25410.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','UNPAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,195410.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(4,NULL,'Restaurant did not respond in time','2026-04-03 05:27:38.144681',22,NULL,'Trường ĐH CNTT (UIT)',25410.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','UNPAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,195410.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(5,NULL,'Restaurant did not respond in time','2026-04-03 06:07:57.797583',22,NULL,'Trường ĐH CNTT (UIT)',21175.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','UNPAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191175.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(6,NULL,'Restaurant did not respond in time','2026-04-03 06:24:02.546488',22,NULL,'Trường ĐH CNTT (UIT)',21175.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','UNPAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191175.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(7,NULL,'Restaurant did not respond in time','2026-04-03 06:24:44.258496',22,NULL,'Trường ĐH CNTT (UIT)',21175.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','UNPAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191175.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(8,NULL,'Restaurant did not respond in time','2026-04-03 06:40:45.262055',22,NULL,'Trường ĐH CNTT (UIT)',21175.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191175.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(9,NULL,'Restaurant did not respond in time','2026-04-03 06:43:14.990232',18,NULL,'Trường ĐH CNTT (UIT)',21175.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191175.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(10,NULL,'Restaurant did not respond in time','2026-04-03 06:55:06.018662',18,NULL,'Trường ĐH CNTT (UIT)',21175.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191175.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(11,NULL,'Restaurant did not respond in time','2026-04-05 03:46:56.222260',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(12,NULL,'No driver available','2026-04-05 06:14:28.588598',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID','2026-04-05 06:25:55.249438',5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(13,NULL,'No driver available','2026-04-07 00:16:42.529203',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID','2026-04-07 00:18:47.911588',5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(14,NULL,'No driver available','2026-04-07 14:42:19.402021',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID','2026-04-07 14:43:35.111708',5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(15,NULL,NULL,'2026-04-07 14:50:47.458710',18,'2026-04-08 16:24:42.536836','Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,17,'DELIVERED','WALLET','PAID','2026-04-07 14:50:53.552605',5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(16,NULL,NULL,'2026-04-08 16:32:57.894121',18,'2026-04-08 16:34:31.687638','Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,17,'DELIVERED','WALLET','PAID','2026-04-08 16:33:23.590129',5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(17,NULL,NULL,'2026-04-08 16:41:18.185309',18,'2026-04-08 16:42:36.461454','Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,17,'DELIVERED','WALLET','PAID','2026-04-08 16:41:41.352403',5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(18,NULL,'Restaurant did not respond in time','2026-04-10 00:14:56.611859',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(19,NULL,NULL,'2026-04-10 00:31:22.705788',18,'2026-04-10 00:33:08.313729','Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,17,'DELIVERED','WALLET','PAID','2026-04-10 00:31:41.257717',5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(20,NULL,NULL,'2026-04-10 00:37:22.332900',18,'2026-04-10 00:38:18.534611','Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,17,'DELIVERED','WALLET','PAID','2026-04-10 00:37:37.698567',5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(21,NULL,'No driver available','2026-04-11 02:23:35.704248',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID','2026-04-11 02:26:51.934369',5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(22,NULL,'Restaurant did not respond in time','2026-04-11 02:25:03.610155',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(23,NULL,'Restaurant did not respond in time','2026-04-11 02:32:40.915808',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(24,NULL,'Restaurant did not respond in time','2026-04-11 02:33:52.085893',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(25,NULL,'Restaurant did not respond in time','2026-04-11 02:36:21.468706',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(26,NULL,'Restaurant did not respond in time','2026-04-11 02:37:04.848050',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(27,NULL,'Restaurant did not respond in time','2026-04-11 02:37:23.435991',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(29,NULL,'Restaurant did not respond in time','2026-04-11 02:40:17.208446',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(30,NULL,'Restaurant did not respond in time','2026-04-11 02:41:59.029001',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(31,NULL,'Restaurant did not respond in time','2026-04-11 02:43:22.464609',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(32,NULL,'Restaurant did not respond in time','2026-04-11 02:46:41.400775',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(33,NULL,'Restaurant did not respond in time','2026-04-11 02:47:17.505367',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(34,NULL,'Restaurant did not respond in time','2026-04-11 02:47:39.790205',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(35,NULL,NULL,'2026-04-11 02:49:44.913364',18,'2026-04-13 14:08:56.697979','Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,17,'DELIVERED','WALLET','PAID','2026-04-11 02:50:00.924560',5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(36,NULL,'Restaurant did not respond in time','2026-04-11 03:28:20.424053',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(37,NULL,'Đơn hàng bị từ chối bởi nhà hàng','2026-04-11 03:28:52.737122',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(38,NULL,'No driver available','2026-04-11 07:28:47.090278',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID','2026-04-11 07:29:10.101694',5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(40,NULL,'Đơn hàng bị hủy','2026-04-13 00:34:51.649194',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(41,NULL,'Đơn hàng bị hủy','2026-04-13 00:45:55.108895',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','REFUNDED',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(42,NULL,'Đơn hàng bị hủy','2026-04-13 00:48:06.806813',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(43,NULL,'Đơn hàng bị hủy','2026-04-13 00:51:32.611856',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(44,NULL,'Đơn hàng bị hủy','2026-04-13 00:58:16.909243',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','REFUNDED',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(45,NULL,'Đơn hàng bị hủy','2026-04-13 01:01:21.883258',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','REFUNDED',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(46,NULL,'Restaurant did not respond in time','2026-04-13 13:33:05.508103',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','REFUNDED',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(47,NULL,'Restaurant did not respond in time','2026-04-13 14:12:42.390335',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','REFUNDED',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(48,NULL,'Restaurant did not respond in time','2026-04-13 14:12:44.572840',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','REFUNDED',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(49,NULL,'Restaurant did not respond in time','2026-04-13 14:26:50.721311',18,NULL,'Trường ĐH CNTT (UIT)',21205.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID',NULL,5,'Không hành, gọi trước khi tới',170000.00,191205.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(50,NULL,NULL,'2026-04-13 14:27:21.651196',18,NULL,'Trường ĐH CNTT (UIT)',26507.00,10.87010000,106.80300000,0.00,33,'READY','WALLET','PAID','2026-04-13 14:27:46.045933',5,'Không hành, gọi trước khi tới',170000.00,196507.00,NULL,NULL,NULL,NULL,1,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(51,NULL,'No driver available','2026-04-13 14:30:14.607551',18,NULL,'Trường ĐH CNTT (UIT)',42411.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID','2026-04-13 14:31:00.251952',5,'Không hành, gọi trước khi tới',170000.00,212411.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(52,NULL,NULL,'2026-04-13 15:36:15.360606',18,NULL,'Trường ĐH CNTT (UIT)',42411.00,10.87010000,106.80300000,0.00,17,'DRIVER_ASSIGNED','WALLET','PAID','2026-04-13 15:50:05.857262',5,'Không hành, gọi trước khi tới',170000.00,212411.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(53,NULL,'No driver available','2026-05-16 09:10:30.592125',18,NULL,'Trường ĐH CNTT (UIT)',21135.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','REFUNDED','2026-05-16 09:10:55.019675',5,'Không hành, gọi trước khi tới',170000.00,191135.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(54,NULL,NULL,'2026-05-16 09:41:06.083023',18,NULL,'Trường ĐH CNTT (UIT)',21135.00,10.87010000,106.80300000,0.00,17,'DRIVER_ASSIGNED','WALLET','PAID','2026-05-16 09:41:34.304942',5,'Không hành, gọi trước khi tới',170000.00,191135.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(55,NULL,'No driver available','2026-05-16 09:43:30.664119',18,NULL,'Trường ĐH CNTT (UIT)',21135.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID','2026-05-16 09:43:56.984504',5,'Không hành, gọi trước khi tới',170000.00,191135.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(56,NULL,'No driver available','2026-05-16 09:45:03.326874',18,NULL,'Trường ĐH CNTT (UIT)',31702.00,10.87010000,106.80300000,0.00,NULL,'REJECTED','WALLET','PAID','2026-05-16 09:45:22.599946',5,'Không hành, gọi trước khi tới',170000.00,201702.00,NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL),
(57,NULL,'Restaurant did not respond in time','2026-11-05 14:20:36.635327',18,NULL,'Đường Tân Lập, 75300, Dong Hoa, Thành phố Hồ Chí Minh, Việt Nam',19051.00,10.87796100,106.81107500,0.00,NULL,'REJECTED','WALLET','CANCELLED',NULL,5,NULL,85000.00,104051.00,3.81,16193.35,68000.00,5,3,'cf30395b31925551b53f53c2e0ed921940d51dcd2bd787e261e5a9b7010b58c4','4d328979-18ed-41c7-87d4-efa3eaf85d67',NULL,'customer','0912345678',NULL,'Bistro Âu Lạc','CANCELLED');
/*!40000 ALTER TABLE `orders` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `voucher_order` (
  `order_id` bigint(20) NOT NULL,
  `voucher_id` bigint(20) DEFAULT NULL,
  KEY `FKd7f74paunm85bbug2aidesuug` (`order_id`),
  CONSTRAINT `FKd7f74paunm85bbug2aidesuug` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `voucher_order` WRITE;
/*!40000 ALTER TABLE `voucher_order` DISABLE KEYS */;
INSERT INTO `voucher_order` VALUES
(3,14),
(4,14),
(5,14),
(6,14),
(7,14),
(8,14),
(9,14),
(10,14),
(11,14),
(12,14),
(13,14),
(14,14),
(15,14),
(16,14),
(17,14),
(18,14),
(19,14),
(20,14),
(21,14),
(22,14),
(23,14),
(24,14),
(25,14),
(26,14),
(27,14),
(29,14),
(30,14),
(31,14),
(32,14),
(33,14),
(34,14),
(35,14),
(36,14),
(37,14),
(38,14),
(40,14),
(41,14),
(42,14),
(43,14),
(44,14),
(45,14),
(46,14),
(47,14),
(48,14),
(49,14),
(50,14),
(51,14),
(52,14),
(53,14),
(54,14),
(55,14),
(56,14);
/*!40000 ALTER TABLE `voucher_order` ENABLE KEYS */;
UNLOCK TABLES;

CREATE DATABASE /*!32312 IF NOT EXISTS*/ `eatzy_cart_db` /*!40100 DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_uca1400_ai_ci */;

USE `eatzy_cart_db`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `cart_item_options` (
  `cart_option_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `option_id` bigint(20) NOT NULL,
  `cart_item_id` bigint(20) NOT NULL,
  PRIMARY KEY (`cart_option_id`),
  KEY `FKrkqjsm24carqadm4bamge81vl` (`cart_item_id`),
  CONSTRAINT `FKrkqjsm24carqadm4bamge81vl` FOREIGN KEY (`cart_item_id`) REFERENCES `cart_items` (`cart_item_id`)
) ENGINE=InnoDB AUTO_INCREMENT=8 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `cart_item_options` WRITE;
/*!40000 ALTER TABLE `cart_item_options` DISABLE KEYS */;
INSERT INTO `cart_item_options` VALUES
(1,1,1),
(2,4,1),
(3,6,1),
(6,94,4),
(7,98,4);
/*!40000 ALTER TABLE `cart_item_options` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `cart_items` (
  `cart_item_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `dish_id` bigint(20) NOT NULL,
  `quantity` int(11) NOT NULL,
  `cart_id` bigint(20) NOT NULL,
  PRIMARY KEY (`cart_item_id`),
  KEY `FKpcttvuq4mxppo8sxggjtn5i2c` (`cart_id`),
  CONSTRAINT `FKpcttvuq4mxppo8sxggjtn5i2c` FOREIGN KEY (`cart_id`) REFERENCES `carts` (`cart_id`)
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `cart_items` WRITE;
/*!40000 ALTER TABLE `cart_items` DISABLE KEYS */;
INSERT INTO `cart_items` VALUES
(1,1,2,1),
(2,2,2,1),
(4,27,1,3);
/*!40000 ALTER TABLE `cart_items` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `carts` (
  `cart_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `customer_id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `version` bigint(20) DEFAULT 0,
  PRIMARY KEY (`cart_id`),
  UNIQUE KEY `uk_cart_customer_restaurant` (`customer_id`,`restaurant_id`),
  KEY `idx_cart_customer_id` (`customer_id`,`cart_id`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `carts` WRITE;
/*!40000 ALTER TABLE `carts` DISABLE KEYS */;
INSERT INTO `carts` VALUES
(1,'2026-05-18 02:15:38.549143',1,1,'2026-05-18 02:15:38.549176',0),
(3,'2026-11-05 14:02:11.538628',17,5,'2026-11-05 14:02:11.539394',0);
/*!40000 ALTER TABLE `carts` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `event_outbox` (
  `attempts` int(11) NOT NULL,
  `published` bit(1) NOT NULL,
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `next_attempt_at` datetime(6) DEFAULT NULL,
  `published_at` datetime(6) DEFAULT NULL,
  `topic` varchar(80) NOT NULL,
  `message_key` varchar(120) DEFAULT NULL,
  `payload_type` varchar(180) NOT NULL,
  `payload` longtext NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_event_outbox_due` (`published`,`next_attempt_at`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `event_outbox` WRITE;
/*!40000 ALTER TABLE `event_outbox` DISABLE KEYS */;
INSERT INTO `event_outbox` VALUES
(1,0x01,1,'2026-11-05 13:49:01.439855','2026-11-05 13:48:41.149309','cart_events_topic',NULL,'java.util.Map','{\"restaurantTypeIds\":[2,4],\"action\":\"ITEM_ADDED\",\"restaurantId\":5,\"userId\":18,\"eventId\":\"600b6fc2-4641-4c2a-b567-47472196ff75\"}'),
(1,0x01,2,'2026-11-05 14:02:44.097341','2026-11-05 14:02:14.676692','cart_events_topic',NULL,'java.util.Map','{\"restaurantTypeIds\":[2,4],\"action\":\"ITEM_ADDED\",\"restaurantId\":5,\"userId\":17,\"eventId\":\"a9e4b3e6-6c5f-4aed-aaee-ce61daa43f8c\"}');
/*!40000 ALTER TABLE `event_outbox` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `flyway_schema_history` (
  `installed_rank` int(11) NOT NULL,
  `version` varchar(50) DEFAULT NULL,
  `description` varchar(200) NOT NULL,
  `type` varchar(20) NOT NULL,
  `script` varchar(1000) NOT NULL,
  `checksum` int(11) DEFAULT NULL,
  `installed_by` varchar(100) NOT NULL,
  `installed_on` timestamp NOT NULL DEFAULT current_timestamp(),
  `execution_time` int(11) NOT NULL,
  `success` tinyint(1) NOT NULL,
  PRIMARY KEY (`installed_rank`),
  KEY `flyway_schema_history_s_idx` (`success`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `flyway_schema_history` WRITE;
/*!40000 ALTER TABLE `flyway_schema_history` DISABLE KEYS */;
INSERT INTO `flyway_schema_history` VALUES
(1,'1','Owner-approved legacy adoption after restored-copy verification','BASELINE','Owner-approved legacy adoption after restored-copy verification',NULL,'root','2026-11-02 16:00:49',0,1),
(2,'2','cart read index','SQL','V2__cart_read_index.sql',-1711833893,'root','2026-11-02 16:00:49',19,1);
/*!40000 ALTER TABLE `flyway_schema_history` ENABLE KEYS */;
UNLOCK TABLES;

CREATE DATABASE /*!32312 IF NOT EXISTS*/ `eatzy_payment_db` /*!40100 DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_uca1400_ai_ci */;

USE `eatzy_payment_db`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `flyway_schema_history` (
  `installed_rank` int(11) NOT NULL,
  `version` varchar(50) DEFAULT NULL,
  `description` varchar(200) NOT NULL,
  `type` varchar(20) NOT NULL,
  `script` varchar(1000) NOT NULL,
  `checksum` int(11) DEFAULT NULL,
  `installed_by` varchar(100) NOT NULL,
  `installed_on` timestamp NOT NULL DEFAULT current_timestamp(),
  `execution_time` int(11) NOT NULL,
  `success` tinyint(1) NOT NULL,
  PRIMARY KEY (`installed_rank`),
  KEY `flyway_schema_history_s_idx` (`success`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `flyway_schema_history` WRITE;
/*!40000 ALTER TABLE `flyway_schema_history` DISABLE KEYS */;
INSERT INTO `flyway_schema_history` VALUES
(1,'1','Owner-approved legacy adoption after restored-copy verification','BASELINE','Owner-approved legacy adoption after restored-copy verification',NULL,'root','2026-11-02 16:00:54',0,1);
/*!40000 ALTER TABLE `flyway_schema_history` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `order_payments` (
  `amount` decimal(15,2) DEFAULT NULL,
  `cancelled` bit(1) NOT NULL,
  `settled` bit(1) NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `customer_id` bigint(20) DEFAULT NULL,
  `driver_id` bigint(20) DEFAULT NULL,
  `expires_at` datetime(6) DEFAULT NULL,
  `order_id` bigint(20) NOT NULL,
  `version` bigint(20) DEFAULT NULL,
  `provider_reference` varchar(100) DEFAULT NULL,
  `provider_transaction` varchar(100) DEFAULT NULL,
  `method` varchar(255) DEFAULT NULL,
  `payment_url` text DEFAULT NULL,
  `status` varchar(255) NOT NULL,
  PRIMARY KEY (`order_id`),
  UNIQUE KEY `uk_order_payment_provider_ref` (`provider_reference`),
  UNIQUE KEY `UK8te08ov136isyt62dg29a8gm0` (`provider_transaction`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `order_payments` WRITE;
/*!40000 ALTER TABLE `order_payments` DISABLE KEYS */;
INSERT INTO `order_payments` VALUES
(NULL,0x01,0x00,'2026-11-05 14:40:12.977545',NULL,NULL,NULL,57,1,NULL,NULL,NULL,NULL,'CANCELLED');
/*!40000 ALTER TABLE `order_payments` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `payment_operations` (
  `created_at` datetime(6) NOT NULL,
  `order_id` bigint(20) NOT NULL,
  `version` bigint(20) DEFAULT NULL,
  `payload_hash` varchar(64) NOT NULL,
  `operation_key` varchar(160) NOT NULL,
  `result_json` text NOT NULL,
  PRIMARY KEY (`operation_key`),
  KEY `idx_payment_operation_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `payment_operations` WRITE;
/*!40000 ALTER TABLE `payment_operations` DISABLE KEYS */;
INSERT INTO `payment_operations` VALUES
('2026-11-05 14:40:12.970772',57,1,'a18fdd1cf457d3f3d17d7e54ae8ec6189306fbaafcd50abc19b610bb65158026','order:57:cancel','{\"success\":true,\"terminal\":true,\"status\":\"CANCELLED\",\"orderId\":57,\"amount\":null,\"customerId\":null,\"message\":\"Payment operation recorded\",\"redirect\":false}');
/*!40000 ALTER TABLE `payment_operations` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `payment_settlement_review` (
  `order_id` bigint(20) NOT NULL,
  `received_at` datetime(6) NOT NULL,
  `version` bigint(20) DEFAULT NULL,
  `status` varchar(255) NOT NULL,
  `event_json` text NOT NULL,
  PRIMARY KEY (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `payment_settlement_review` WRITE;
/*!40000 ALTER TABLE `payment_settlement_review` DISABLE KEYS */;
/*!40000 ALTER TABLE `payment_settlement_review` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `voucher_reservations` (
  `active` bit(1) NOT NULL,
  `customer_id` bigint(20) NOT NULL,
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `order_id` bigint(20) NOT NULL,
  `voucher_id` bigint(20) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voucher_order` (`order_id`,`voucher_id`),
  KEY `idx_voucher_customer_active` (`voucher_id`,`customer_id`,`active`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `voucher_reservations` WRITE;
/*!40000 ALTER TABLE `voucher_reservations` DISABLE KEYS */;
/*!40000 ALTER TABLE `voucher_reservations` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `voucher_restaurant` (
  `voucher_id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) DEFAULT NULL,
  KEY `FKggh4ifcd7jch3ma0hveygrtfl` (`voucher_id`),
  CONSTRAINT `FKggh4ifcd7jch3ma0hveygrtfl` FOREIGN KEY (`voucher_id`) REFERENCES `vouchers` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `voucher_restaurant` WRITE;
/*!40000 ALTER TABLE `voucher_restaurant` DISABLE KEYS */;
INSERT INTO `voucher_restaurant` VALUES
(1,1),
(2,1),
(3,1),
(4,2),
(5,2),
(6,2),
(7,3),
(8,3),
(9,3),
(10,4),
(11,4),
(12,4),
(13,5),
(14,5),
(15,5),
(16,6),
(17,6),
(18,6),
(19,7),
(20,7),
(21,7),
(22,8),
(23,8),
(24,8),
(25,9),
(26,9),
(27,9),
(28,10),
(29,10),
(30,10),
(31,11),
(32,11),
(33,11),
(34,12),
(35,12),
(36,12),
(37,13),
(38,13),
(39,13),
(40,14),
(41,14),
(42,14),
(43,15),
(44,15),
(45,15),
(46,1),
(46,2),
(46,6),
(46,7),
(46,10),
(46,11),
(46,13),
(46,15),
(47,3),
(47,4),
(47,5),
(47,8),
(47,9),
(47,14),
(48,12),
(48,8),
(48,4),
(49,1),
(49,2),
(49,3),
(49,4),
(49,5),
(49,6),
(49,7),
(49,8),
(49,9),
(49,10),
(49,11),
(49,12),
(49,13),
(49,14),
(49,15),
(50,6),
(50,13),
(50,12);
/*!40000 ALTER TABLE `voucher_restaurant` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `vouchers` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `active` bit(1) DEFAULT NULL,
  `code` varchar(100) NOT NULL,
  `description` text DEFAULT NULL,
  `discount_type` varchar(255) DEFAULT NULL,
  `discount_value` decimal(10,2) DEFAULT NULL,
  `end_date` datetime(6) DEFAULT NULL,
  `max_discount_amount` decimal(10,2) DEFAULT NULL,
  `min_order_value` decimal(10,2) DEFAULT NULL,
  `remaining_quantity` int(11) DEFAULT NULL,
  `start_date` datetime(6) DEFAULT NULL,
  `total_quantity` int(11) DEFAULT NULL,
  `usage_limit_per_user` int(11) DEFAULT NULL,
  `version` bigint(20) DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK30ftp2biebbvpik8e49wlmady` (`code`)
) ENGINE=InnoDB AUTO_INCREMENT=51 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `vouchers` WRITE;
/*!40000 ALTER TABLE `vouchers` DISABLE KEYS */;
INSERT INTO `vouchers` VALUES
(1,0x01,'B4_WELCOME','Giảm 20k cho đơn đầu tiên','FIXED',20000.00,'2026-12-31 23:59:59.000000',20000.00,50000.00,99,'2026-01-01 00:00:00.000000',100,1,0),
(2,0x01,'B4_VIP','Giảm 10% cho khách quen','PERCENTAGE',10.00,'2026-12-31 23:59:59.000000',20000.00,100000.00,196,'2026-01-01 00:00:00.000000',200,5,0),
(3,0x01,'B4_FREESHIP','Miễn phí vận chuyển KTX','FREESHIP',150000.00,'2026-12-31 23:59:59.000000',15000.00,40000.00,500,'2026-01-01 00:00:00.000000',500,10,0),
(4,0x01,'COHAI_MAM','Tặng 1 ly nước sấu (trừ tiền)','FIXED',15000.00,'2026-12-31 23:59:59.000000',15000.00,60000.00,100,'2026-01-01 00:00:00.000000',100,2,0),
(5,0x01,'COHAI_10','Giảm 10% khi mua 2 mẹt','PERCENTAGE',10.00,'2026-12-31 23:59:59.000000',30000.00,100000.00,99,'2026-01-01 00:00:00.000000',100,2,0),
(6,0x01,'COHAI_GROUP','Giảm 30k cho nhóm 4 người','FIXED',30000.00,'2026-12-31 23:59:59.000000',30000.00,200000.00,50,'2026-01-01 00:00:00.000000',50,1,0),
(7,0x01,'PIZZA_SV','Đồng giá 59k Pizza nhỏ','FIXED',20000.00,'2026-12-31 23:59:59.000000',20000.00,79000.00,199,'2026-01-01 00:00:00.000000',200,3,0),
(8,0x01,'PIZZA_MUA2','Giảm 20% khi mua 2 cái','PERCENTAGE',20.00,'2026-12-31 23:59:59.000000',100000.00,150000.00,100,'2026-01-01 00:00:00.000000',100,2,0),
(9,0x01,'PIZZA_COKE','Tặng 1 Coke 1.5L (trừ tiền)','FIXED',20000.00,'2026-12-31 23:59:59.000000',20000.00,120000.00,100,'2026-01-01 00:00:00.000000',100,1,0),
(10,0x01,'GA_CRISPY','Giảm 15k combo gà giòn','FIXED',15000.00,'2026-12-31 23:59:59.000000',15000.00,60000.00,150,'2026-01-01 00:00:00.000000',150,2,0),
(11,0x01,'GA_PARTY','Giảm 50k cho Party Set','FIXED',50000.00,'2026-12-31 23:59:59.000000',50000.00,250000.00,50,'2026-01-01 00:00:00.000000',50,1,0),
(12,0x01,'GA_STUDENT','Ưu đãi sinh viên giảm 5%','PERCENTAGE',5.00,'2026-12-31 23:59:59.000000',10000.00,30000.00,500,'2026-01-01 00:00:00.000000',500,10,0),
(13,0x01,'BISTRO_DATE','Giảm 15% cho cặp đôi','PERCENTAGE',15.00,'2026-12-31 23:59:59.000000',100000.00,150000.00,99,'2026-01-01 00:00:00.000000',100,1,0),
(14,0x01,'BISTRO_WINE','Giảm 20k món Beefsteak','FIXED',20000.00,'2026-12-31 23:59:59.000000',20000.00,80000.00,95,'2026-01-01 00:00:00.000000',100,2,0),
(15,0x01,'BISTRO_NEW','Món mới giảm 10%','PERCENTAGE',10.00,'2026-12-31 23:59:59.000000',50000.00,100000.00,200,'2026-01-01 00:00:00.000000',200,1,0),
(16,0x01,'PHO_SANG','Giảm 5k ăn sáng (6h-9h)','FIXED',5000.00,'2026-12-31 23:59:59.000000',5000.00,35000.00,299,'2026-01-01 00:00:00.000000',300,10,0),
(17,0x01,'PHO_DEM','Giảm 10k ăn đêm (22h-2h)','FIXED',10000.00,'2026-12-31 23:59:59.000000',10000.00,40000.00,300,'2026-01-01 00:00:00.000000',300,10,0),
(18,0x01,'PHO_QUAY','Tặng 1 phần quẩy','FIXED',5000.00,'2026-12-31 23:59:59.000000',5000.00,45000.00,500,'2026-01-01 00:00:00.000000',500,5,0),
(19,0x01,'COM_TRUA','Giảm 5k cơm trưa','FIXED',5000.00,'2026-12-31 23:59:59.000000',5000.00,30000.00,200,'2026-01-01 00:00:00.000000',200,5,0),
(20,0x01,'COM_CANH','Tặng canh chua','FIXED',5000.00,'2026-12-31 23:59:59.000000',5000.00,35000.00,100,'2026-01-01 00:00:00.000000',100,2,0),
(21,0x01,'COM_ME','Giảm 10% đơn trên 100k','PERCENTAGE',10.00,'2026-12-31 23:59:59.000000',20000.00,100000.00,49,'2026-01-01 00:00:00.000000',50,1,0),
(22,0x01,'OPPA_KOREA','Giảm 15k món Hàn','FIXED',15000.00,'2026-12-31 23:59:59.000000',15000.00,70000.00,149,'2026-01-01 00:00:00.000000',150,2,0),
(23,0x01,'OPPA_SPICY','Thử thách cay giảm 10%','PERCENTAGE',10.00,'2026-12-31 23:59:59.000000',20000.00,50000.00,100,'2026-01-01 00:00:00.000000',100,1,0),
(24,0x01,'OPPA_TOK','Tặng Tokbokki (Trừ tiền)','FIXED',35000.00,'2026-12-31 23:59:59.000000',35000.00,150000.00,50,'2026-01-01 00:00:00.000000',50,1,0),
(25,0x01,'HOUSE_SEA','Giảm 20% Pizza Hải Sản','PERCENTAGE',20.00,'2026-12-31 23:59:59.000000',50000.00,150000.00,99,'2026-01-01 00:00:00.000000',100,2,0),
(26,0x01,'HOUSE_BIG','Mua L giảm 30k','FIXED',30000.00,'2026-12-31 23:59:59.000000',30000.00,180000.00,100,'2026-01-01 00:00:00.000000',100,2,0),
(27,0x01,'HOUSE_CHEESE','Free Viền Phô Mai','FIXED',30000.00,'2026-12-31 23:59:59.000000',30000.00,150000.00,100,'2026-01-01 00:00:00.000000',100,1,0),
(28,0x01,'CHAO_3NGON','Giảm 5k cho đơn 40k','FIXED',5000.00,'2026-12-31 23:59:59.000000',5000.00,40000.00,199,'2026-01-01 00:00:00.000000',200,5,0),
(29,0x01,'CHAO_SUA','Tặng sữa đậu nành','FIXED',10000.00,'2026-12-31 23:59:59.000000',10000.00,50000.00,200,'2026-01-01 00:00:00.000000',200,5,0),
(30,0x01,'CHAO_FULL','Giảm 10% phần đặc biệt','PERCENTAGE',10.00,'2026-12-31 23:59:59.000000',10000.00,55000.00,100,'2026-01-01 00:00:00.000000',100,2,0),
(31,0x01,'HUE_SATE','Giảm 5k bún bò','FIXED',5000.00,'2026-12-31 23:59:59.000000',5000.00,45000.00,200,'2026-01-01 00:00:00.000000',200,5,0),
(32,0x01,'HUE_COMBO','Combo 2 tô giảm 15k','FIXED',15000.00,'2026-12-31 23:59:59.000000',15000.00,90000.00,100,'2026-01-01 00:00:00.000000',100,2,0),
(33,0x01,'HUE_MIA','Tặng nước mía','FIXED',10000.00,'2026-12-31 23:59:59.000000',10000.00,50000.00,150,'2026-01-01 00:00:00.000000',150,2,0),
(34,0x01,'E1_TRASUA','Giảm 50% ly thứ 2','PERCENTAGE',25.00,'2026-12-31 23:59:59.000000',15000.00,40000.00,199,'2026-01-01 00:00:00.000000',200,10,0),
(35,0x01,'E1_COMBO','Combo ăn vặt giảm 10k','FIXED',10000.00,'2026-12-31 23:59:59.000000',10000.00,60000.00,150,'2026-01-01 00:00:00.000000',150,3,0),
(36,0x01,'E1_SHIP','Freeship nội khu','FIXED',10000.00,'2026-12-31 23:59:59.000000',10000.00,50000.00,300,'2026-01-01 00:00:00.000000',300,10,0),
(37,0x01,'HUTIEU_KHO','Giảm 5k hủ tiếu khô','FIXED',5000.00,'2026-12-31 23:59:59.000000',5000.00,35000.00,199,'2026-01-01 00:00:00.000000',200,5,0),
(38,0x01,'HUTIEU_TO','Tô đặc biệt giảm 10%','PERCENTAGE',10.00,'2026-12-31 23:59:59.000000',10000.00,50000.00,100,'2026-01-01 00:00:00.000000',100,2,0),
(39,0x01,'HUTIEU_DEM','Mã đêm khuya giảm 15k','FIXED',15000.00,'2026-12-31 23:59:59.000000',15000.00,100000.00,100,'2026-01-01 00:00:00.000000',100,5,0),
(40,0x01,'BIG_XXL','Giảm 50k Pizza XXL','FIXED',50000.00,'2026-12-31 23:59:59.000000',50000.00,250000.00,49,'2026-01-01 00:00:00.000000',50,1,0),
(41,0x01,'BIG_FAMILY','Combo gia đình giảm 10%','PERCENTAGE',10.00,'2026-12-31 23:59:59.000000',100000.00,300000.00,50,'2026-01-01 00:00:00.000000',50,1,0),
(42,0x01,'BIG_WINGS','Tặng cánh gà (trừ tiền)','FIXED',60000.00,'2026-12-31 23:59:59.000000',60000.00,300000.00,50,'2026-01-01 00:00:00.000000',50,1,0),
(43,0x01,'GA123_XOI','Giảm 5k cơm gà xối mỡ','FIXED',5000.00,'2026-12-31 23:59:59.000000',5000.00,40000.00,199,'2026-01-01 00:00:00.000000',200,5,0),
(44,0x01,'GA123_RANG','Giảm 10k cơm rang dưa bò','FIXED',10000.00,'2026-12-31 23:59:59.000000',10000.00,45000.00,150,'2026-01-01 00:00:00.000000',150,2,0),
(45,0x01,'GA123_CANH','Tặng canh rong biển','FIXED',10000.00,'2026-12-31 23:59:59.000000',10000.00,40000.00,200,'2026-01-01 00:00:00.000000',200,3,0),
(46,0x01,'FS_TOANKHU','Miễn phí vận chuyển toàn KTX','FREESHIP',NULL,'2026-12-31 23:59:59.000000',15000.00,50000.00,991,'2026-01-01 00:00:00.000000',1000,10,0),
(47,0x01,'TIEC_TUNG','Giảm 30k cho tiệc cuối tuần','FIXED',30000.00,'2026-12-31 23:59:59.000000',30000.00,150000.00,200,'2026-01-01 00:00:00.000000',200,2,0),
(48,0x01,'FS_ANVAT','Freeship cho đơn ăn vặt','FREESHIP',NULL,'2026-12-31 23:59:59.000000',10000.00,30000.00,498,'2026-01-01 00:00:00.000000',500,5,0),
(49,0x01,'FLASH_SALE','Giảm nóng 50k đơn từ 100k','FIXED',50000.00,'2026-12-31 23:59:59.000000',50000.00,100000.00,47,'2026-01-01 00:00:00.000000',50,1,0),
(50,0x01,'FS_DEM','Cứu đói đêm khuya không lo ship','FREESHIP',NULL,'2026-12-31 23:59:59.000000',20000.00,60000.00,298,'2026-01-01 00:00:00.000000',300,10,0);
/*!40000 ALTER TABLE `vouchers` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `wallet_transactions` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `amount` decimal(15,2) DEFAULT NULL,
  `balance_after` decimal(15,2) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `description` text DEFAULT NULL,
  `order_id` bigint(20) DEFAULT NULL,
  `status` varchar(255) DEFAULT NULL,
  `transaction_date` datetime(6) DEFAULT NULL,
  `transaction_type` enum('COD_RECEIVED','COMMISSION_PAID','DELIVERY_EARNING','DEPOSIT','DEPOSIT_VNPAY','PAYMENT','PAYMENT_RECEIVED','REFUND','RESTAURANT_EARNING','VNPAY_RECEIVED','WITHDRAWAL') DEFAULT NULL,
  `wallet_id` bigint(20) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FK8seu7b87ifqi09ghhssusmb0x` (`wallet_id`),
  CONSTRAINT `FK8seu7b87ifqi09ghhssusmb0x` FOREIGN KEY (`wallet_id`) REFERENCES `wallets` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=128 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `wallet_transactions` WRITE;
/*!40000 ALTER TABLE `wallet_transactions` DISABLE KEYS */;
INSERT INTO `wallet_transactions` VALUES
(1,-252006.00,4747994.00,'2026-01-22 16:19:12.329887','Payment for order #1',1,'SUCCESS','2026-01-22 16:19:12.329309','PAYMENT',7),
(2,252006.00,5252006.00,'2026-01-22 16:19:12.451483','Payment received from order #1',1,'SUCCESS','2026-01-22 16:19:12.450489','PAYMENT_RECEIVED',4),
(3,-252006.00,4495988.00,'2026-01-22 16:22:08.509182','Payment for order #2',2,'SUCCESS','2026-01-22 16:22:08.508184','PAYMENT',7),
(4,252006.00,5504012.00,'2026-01-22 16:22:08.674045','Payment received from order #2',2,'SUCCESS','2026-01-22 16:22:08.674045','PAYMENT_RECEIVED',4),
(5,-252006.00,5252006.00,'2026-01-23 02:20:21.136128','Refund for order #1',1,'SUCCESS','2026-01-23 02:20:21.132586','REFUND',4),
(6,252006.00,4747994.00,'2026-01-23 02:20:21.188660','Refund for order #1',1,'SUCCESS','2026-01-23 02:20:21.187664','REFUND',7),
(7,-252006.00,5000000.00,'2026-01-23 02:20:22.471424','Refund for order #2',2,'SUCCESS','2026-01-23 02:20:22.468904','REFUND',4),
(8,252006.00,5000000.00,'2026-01-23 02:20:22.481595','Refund for order #2',2,'SUCCESS','2026-01-23 02:20:22.478541','REFUND',7),
(9,-90900.00,1909100.00,'2026-01-23 02:23:40.194656','Payment for order #3',3,'SUCCESS','2026-01-23 02:23:40.193167','PAYMENT',3),
(10,90900.00,5090900.00,'2026-01-23 02:23:40.265157','Payment received from order #3',3,'SUCCESS','2026-01-23 02:23:40.264150','PAYMENT_RECEIVED',4),
(11,-90900.00,1818200.00,'2026-01-23 02:30:23.325398','Payment for order #4',4,'SUCCESS','2026-01-23 02:30:23.325398','PAYMENT',3),
(12,90900.00,5181800.00,'2026-01-23 02:30:23.387191','Payment received from order #4',4,'SUCCESS','2026-01-23 02:30:23.386184','PAYMENT_RECEIVED',4),
(13,-90900.00,1727300.00,'2026-01-23 02:31:06.418734','Payment for order #5',5,'SUCCESS','2026-01-23 02:31:06.418734','PAYMENT',3),
(14,90900.00,5272700.00,'2026-01-23 02:31:06.587598','Payment received from order #5',5,'SUCCESS','2026-01-23 02:31:06.585049','PAYMENT_RECEIVED',4),
(15,-90900.00,1636400.00,'2026-01-23 02:31:25.991821','Payment for order #6',6,'SUCCESS','2026-01-23 02:31:25.990826','PAYMENT',3),
(16,90900.00,5363600.00,'2026-01-23 02:31:26.081171','Payment received from order #6',6,'SUCCESS','2026-01-23 02:31:26.080170','PAYMENT_RECEIVED',4),
(17,-90900.00,1545500.00,'2026-01-23 02:34:33.260934','Payment for order #7',7,'SUCCESS','2026-01-23 02:34:33.260934','PAYMENT',3),
(18,90900.00,5454500.00,'2026-01-23 02:34:33.323901','Payment received from order #7',7,'SUCCESS','2026-01-23 02:34:33.322897','PAYMENT_RECEIVED',4),
(19,-90900.00,1454600.00,'2026-01-23 02:37:50.826416','Payment for order #8',8,'SUCCESS','2026-01-23 02:37:50.826416','PAYMENT',3),
(20,90900.00,5545400.00,'2026-01-23 02:37:50.884761','Payment received from order #8',8,'SUCCESS','2026-01-23 02:37:50.883753','PAYMENT_RECEIVED',4),
(21,-90900.00,5454500.00,'2026-01-23 03:37:52.422269','Refund for order #7',7,'SUCCESS','2026-01-23 03:37:52.420751','REFUND',4),
(22,90900.00,1545500.00,'2026-01-23 03:37:52.477746','Refund for order #7',7,'SUCCESS','2026-01-23 03:37:52.477746','REFUND',3),
(23,-90900.00,5363600.00,'2026-01-23 03:37:57.416952','Refund for order #8',8,'SUCCESS','2026-01-23 03:37:57.415950','REFUND',4),
(24,90900.00,1636400.00,'2026-01-23 03:37:57.420530','Refund for order #8',8,'SUCCESS','2026-01-23 03:37:57.419356','REFUND',3),
(25,104400.00,5468000.00,'2026-01-23 15:44:09.082688','VNPAY payment received from order #31, Transaction: 15408799',31,'SUCCESS','2026-01-23 15:44:09.081530','VNPAY_RECEIVED',4),
(26,19923.20,3019923.20,'2026-01-23 15:46:15.131631','Delivery earning from order #31',31,'SUCCESS','2026-01-23 15:46:15.130104','DELIVERY_EARNING',2),
(27,104400.00,5572400.00,'2026-01-23 15:46:15.137848','Restaurant earning from order #31 (CÆ¡m Táº¥m B4)',31,'SUCCESS','2026-01-23 15:46:15.137345','RESTAURANT_EARNING',4),
(28,-124323.20,5552476.80,'2026-01-23 15:46:15.241338','Commission paid to driver and restaurant for order #31',31,'SUCCESS','2026-01-23 15:46:15.240350','COMMISSION_PAID',4),
(29,104400.00,5532553.60,'2026-01-23 15:56:57.182539','VNPAY payment received from order #32, Transaction: 15408812',32,'SUCCESS','2026-01-23 15:56:57.178011','VNPAY_RECEIVED',4),
(30,19923.20,3059769.60,'2026-01-23 15:58:04.897826','Delivery earning from order #32',32,'SUCCESS','2026-01-23 15:58:04.897826','DELIVERY_EARNING',2),
(31,104400.00,5636953.60,'2026-01-23 15:58:04.906243','Restaurant earning from order #32 (CÆ¡m Táº¥m B4)',32,'SUCCESS','2026-01-23 15:58:04.905245','RESTAURANT_EARNING',4),
(32,-124323.20,5617030.40,'2026-01-23 15:58:04.992286','Commission paid to driver and restaurant for order #32',32,'SUCCESS','2026-01-23 15:58:04.991268','COMMISSION_PAID',4),
(33,116000.00,5608707.20,'2026-01-26 16:58:58.772762','VNPAY payment received from order #46, Transaction: 15411575',46,'SUCCESS','2026-01-26 16:58:58.770808','VNPAY_RECEIVED',4),
(34,-116000.00,9884000.00,'2026-01-28 06:43:37.996250','Refund for order #46',46,'SUCCESS','2026-01-28 06:43:37.993246','REFUND',1),
(35,116000.00,1752400.00,'2026-01-28 06:43:38.097525','Refund for order #46',46,'SUCCESS','2026-01-28 06:43:38.088789','REFUND',3),
(36,-171175.00,1581225.00,'2026-02-16 03:40:15.133403','Payment for order #48',48,'SUCCESS','2026-02-16 03:40:15.132208','PAYMENT',3),
(37,171175.00,10055175.00,'2026-02-16 03:40:15.146720','Payment received from order #48',48,'SUCCESS','2026-02-16 03:40:15.145707','PAYMENT_RECEIVED',1),
(38,-171175.00,9884000.00,'2026-02-18 16:02:41.293295','Refund for order #48',48,'SUCCESS','2026-02-18 16:02:41.292263','REFUND',1),
(39,171175.00,1752400.00,'2026-02-18 16:02:41.336303','Refund for order #48',48,'SUCCESS','2026-02-18 16:02:41.335797','REFUND',3),
(40,-191175.00,808825.00,'2026-04-03 06:40:52.563162','Payment for order #8',8,'SUCCESS','2026-04-03 06:40:52.559392','PAYMENT',22),
(41,-191175.00,1561225.00,'2026-04-03 06:43:16.631115','Payment for order #9',9,'SUCCESS','2026-04-03 06:43:16.630108','PAYMENT',3),
(42,-191175.00,1370050.00,'2026-04-03 06:55:07.653837','Payment for order #10',10,'SUCCESS','2026-04-03 06:55:07.643025','PAYMENT',3),
(43,191175.00,10075175.00,'2026-04-03 06:55:07.970268','Payment received from order #10',10,'SUCCESS','2026-04-03 06:55:07.969721','PAYMENT_RECEIVED',1),
(44,-191205.00,1178845.00,'2026-04-05 03:46:58.108982','Payment for order #11',11,'SUCCESS','2026-04-05 03:46:58.106651','PAYMENT',3),
(45,191205.00,10266380.00,'2026-04-05 03:46:58.285820','Payment received from order #11',11,'SUCCESS','2026-04-05 03:46:58.285820','PAYMENT_RECEIVED',1),
(46,-191205.00,987640.00,'2026-04-05 06:14:35.374898','Payment for order #12',12,'SUCCESS','2026-04-05 06:14:35.370883','PAYMENT',3),
(47,191205.00,10457585.00,'2026-04-05 06:14:35.592410','Payment received from order #12',12,'SUCCESS','2026-04-05 06:14:35.591331','PAYMENT_RECEIVED',1),
(48,-191205.00,796435.00,'2026-04-07 00:16:47.421996','Payment for order #13',13,'SUCCESS','2026-04-07 00:16:47.419466','PAYMENT',3),
(49,191205.00,10648790.00,'2026-04-07 00:16:47.590713','Payment received from order #13',13,'SUCCESS','2026-04-07 00:16:47.589704','PAYMENT_RECEIVED',1),
(50,-191205.00,605230.00,'2026-04-07 14:42:24.632354','Payment for order #14',14,'SUCCESS','2026-04-07 14:42:24.629184','PAYMENT',3),
(51,-191205.00,414025.00,'2026-04-07 14:50:48.695760','Payment for order #15',15,'SUCCESS','2026-04-07 14:50:48.693233','PAYMENT',3),
(52,-191205.00,222820.00,'2026-04-08 16:33:01.043079','Payment for order #16',16,'SUCCESS','2026-04-08 16:33:01.040543','PAYMENT',3),
(53,-191205.00,2029615.00,'2026-04-08 16:41:20.121851','Payment for order #17',17,'SUCCESS','2026-04-08 16:41:20.114384','PAYMENT',3),
(54,18024.25,NULL,'2026-04-08 16:42:36.629680','Delivery earning from order #17',17,'SUCCESS',NULL,'DELIVERY_EARNING',2),
(55,-191205.00,1838410.00,'2026-04-10 00:14:59.156160','Payment for order #18',18,'SUCCESS','2026-04-10 00:14:59.153811','PAYMENT',3),
(56,-191205.00,1647205.00,'2026-04-10 00:31:25.120110','Payment for order #19',19,'SUCCESS','2026-04-10 00:31:25.116582','PAYMENT',3),
(57,18024.25,NULL,'2026-04-10 00:33:08.416334','Delivery earning from order #19',19,'SUCCESS',NULL,'DELIVERY_EARNING',2),
(58,-191205.00,1456000.00,'2026-04-10 00:37:23.363948','Payment for order #20',20,'SUCCESS','2026-04-10 00:37:23.361038','PAYMENT',3),
(59,18024.25,NULL,'2026-04-10 00:38:18.618622','Delivery earning from order #20',20,'SUCCESS',NULL,'DELIVERY_EARNING',2),
(60,136000.00,NULL,'2026-04-10 00:38:18.653444','Restaurant earning from order #20 (Bistro Ã‚u Láº¡c)',20,'SUCCESS',NULL,'RESTAURANT_EARNING',8),
(61,-154024.25,NULL,'2026-04-10 00:38:18.675851','Commission paid to driver and restaurant for order #20',20,'SUCCESS',NULL,'COMMISSION_PAID',5),
(62,-191205.00,1264795.00,'2026-04-11 02:23:39.150861','Payment for order #21',21,'SUCCESS','2026-04-11 02:23:39.148217','PAYMENT',3),
(63,-191205.00,1073590.00,'2026-04-11 02:25:04.541741','Payment for order #22',22,'SUCCESS','2026-04-11 02:25:04.541741','PAYMENT',3),
(64,-191205.00,882385.00,'2026-04-11 02:32:41.459125','Payment for order #23',23,'SUCCESS','2026-04-11 02:32:41.458119','PAYMENT',3),
(65,-191205.00,691180.00,'2026-04-11 02:33:52.562988','Payment for order #24',24,'SUCCESS','2026-04-11 02:33:52.562307','PAYMENT',3),
(66,-191205.00,499975.00,'2026-04-11 02:36:21.940282','Payment for order #25',25,'SUCCESS','2026-04-11 02:36:21.940282','PAYMENT',3),
(67,-191205.00,308770.00,'2026-04-11 02:37:05.501754','Payment for order #26',26,'SUCCESS','2026-04-11 02:37:05.501248','PAYMENT',3),
(68,-191205.00,117565.00,'2026-04-11 02:37:23.975625','Payment for order #27',27,'SUCCESS','2026-04-11 02:37:23.975625','PAYMENT',3),
(69,-191205.00,109816360.00,'2026-04-11 02:40:17.679324','Payment for order #29',29,'SUCCESS','2026-04-11 02:40:17.678317','PAYMENT',3),
(70,-191205.00,109625155.00,'2026-04-11 02:41:59.539249','Payment for order #30',30,'SUCCESS','2026-04-11 02:41:59.538244','PAYMENT',3),
(71,-191205.00,109433950.00,'2026-04-11 02:43:23.084378','Payment for order #31',31,'SUCCESS','2026-04-11 02:43:23.082676','PAYMENT',3),
(72,-191205.00,109242745.00,'2026-04-11 02:46:41.884718','Payment for order #32',32,'SUCCESS','2026-04-11 02:46:41.884718','PAYMENT',3),
(73,-191205.00,109051540.00,'2026-04-11 02:47:18.041731','Payment for order #33',33,'SUCCESS','2026-04-11 02:47:18.041731','PAYMENT',3),
(74,-191205.00,108860335.00,'2026-04-11 02:47:40.694799','Payment for order #34',34,'SUCCESS','2026-04-11 02:47:40.694799','PAYMENT',3),
(75,-191205.00,108669130.00,'2026-04-11 02:49:45.400409','Payment for order #35',35,'SUCCESS','2026-04-11 02:49:45.400409','PAYMENT',3),
(76,-191205.00,108477925.00,'2026-04-11 03:28:22.075096','Payment for order #36',36,'SUCCESS','2026-04-11 03:28:22.074088','PAYMENT',3),
(77,-191205.00,108286720.00,'2026-04-11 03:28:53.179128','Payment for order #37',37,'SUCCESS','2026-04-11 03:28:53.177619','PAYMENT',3),
(78,-191205.00,108095515.00,'2026-04-11 07:28:51.168084','Payment for order #38',38,'SUCCESS','2026-04-11 07:28:51.164627','PAYMENT',3),
(79,-191205.00,107904310.00,'2026-04-13 00:34:52.469980','Payment for order #40',40,'SUCCESS','2026-04-13 00:34:52.466009','PAYMENT',3),
(80,-191205.00,107713105.00,'2026-04-13 00:45:56.323197','Payment for order #41',41,'SUCCESS','2026-04-13 00:45:56.322192','PAYMENT',3),
(81,191205.00,10839995.00,'2026-04-13 00:45:56.380582','Payment received from order #41',41,'SUCCESS','2026-04-13 00:45:56.380582','PAYMENT_RECEIVED',1),
(82,-191205.00,10648790.00,'2026-04-13 00:46:04.986624','Refund for order #41',41,'SUCCESS','2026-04-13 00:46:04.986624','REFUND',1),
(83,191205.00,107904310.00,'2026-04-13 00:46:04.989137','Refund for order #41',41,'SUCCESS','2026-04-13 00:46:04.989137','REFUND',3),
(84,-191205.00,107713105.00,'2026-04-13 00:48:07.877824','Payment for order #42',42,'SUCCESS','2026-04-13 00:48:07.876815','PAYMENT',3),
(85,-191205.00,107521900.00,'2026-04-13 00:51:33.622378','Payment for order #43',43,'SUCCESS','2026-04-13 00:51:33.619729','PAYMENT',3),
(86,-191205.00,10457585.00,'2026-04-13 00:56:22.528233','Refund for order #40',40,'SUCCESS','2026-04-13 00:56:22.526704','REFUND',1),
(87,191205.00,107713105.00,'2026-04-13 00:56:22.531927','Refund for order #40',40,'SUCCESS','2026-04-13 00:56:22.531927','REFUND',3),
(88,-191205.00,107521900.00,'2026-04-13 00:58:18.068126','Payment for order #44',44,'SUCCESS','2026-04-13 00:58:18.065565','PAYMENT',3),
(89,191205.00,10648790.00,'2026-04-13 00:58:18.170663','Payment received from order #44',44,'SUCCESS','2026-04-13 00:58:18.170156','PAYMENT_RECEIVED',1),
(90,-191205.00,10457585.00,'2026-04-13 00:58:28.964115','Refund for order #44',44,'SUCCESS','2026-04-13 00:58:28.963585','REFUND',1),
(91,191205.00,107713105.00,'2026-04-13 00:58:28.966744','Refund for order #44',44,'SUCCESS','2026-04-13 00:58:28.966744','REFUND',3),
(92,-191205.00,107521900.00,'2026-04-13 01:01:22.333922','Payment for order #45',45,'SUCCESS','2026-04-13 01:01:22.332864','PAYMENT',3),
(93,191205.00,10648790.00,'2026-04-13 01:01:22.380671','Payment received from order #45',45,'SUCCESS','2026-04-13 01:01:22.380153','PAYMENT_RECEIVED',1),
(94,-191205.00,10457585.00,'2026-04-13 01:01:29.475939','Refund for order #45',45,'SUCCESS','2026-04-13 01:01:29.475939','REFUND',1),
(95,191205.00,107713105.00,'2026-04-13 01:01:29.478985','Refund for order #45',45,'SUCCESS','2026-04-13 01:01:29.478985','REFUND',3),
(96,-191205.00,107521900.00,'2026-04-13 13:33:11.054506','Payment for order #46',46,'SUCCESS','2026-04-13 13:33:11.050211','PAYMENT',3),
(97,191205.00,10648790.00,'2026-04-13 13:33:11.264550','Payment received from order #46',46,'SUCCESS','2026-04-13 13:33:11.263501','PAYMENT_RECEIVED',1),
(98,-191205.00,10457585.00,'2026-04-13 13:48:07.728616','Refund for order #46',46,'SUCCESS','2026-04-13 13:48:07.727104','REFUND',1),
(99,191205.00,107713105.00,'2026-04-13 13:48:07.741823','Refund for order #46',46,'SUCCESS','2026-04-13 13:48:07.741304','REFUND',3),
(100,18024.25,NULL,'2026-04-13 14:08:58.777635','Delivery earning from order #35',35,'SUCCESS',NULL,'DELIVERY_EARNING',2),
(101,136000.00,NULL,'2026-04-13 14:08:58.850092','Restaurant earning from order #35 (Bistro Ã‚u Láº¡c)',35,'SUCCESS',NULL,'RESTAURANT_EARNING',8),
(102,-154024.25,NULL,'2026-04-13 14:08:58.878759','Commission paid to driver and restaurant for order #35',35,'SUCCESS',NULL,'COMMISSION_PAID',5),
(103,-191205.00,107521900.00,'2026-04-13 14:12:43.243844','Payment for order #47',47,'SUCCESS','2026-04-13 14:12:43.242768','PAYMENT',3),
(104,191205.00,10648790.00,'2026-04-13 14:12:43.276056','Payment received from order #47',47,'SUCCESS','2026-04-13 14:12:43.275507','PAYMENT_RECEIVED',1),
(105,-191205.00,107330695.00,'2026-04-13 14:12:44.983820','Payment for order #48',48,'SUCCESS','2026-04-13 14:12:44.983205','PAYMENT',3),
(106,191205.00,10839995.00,'2026-04-13 14:12:45.002970','Payment received from order #48',48,'SUCCESS','2026-04-13 14:12:45.002970','PAYMENT_RECEIVED',1),
(107,-191205.00,107139490.00,'2026-04-13 14:26:51.987427','Payment for order #49',49,'SUCCESS','2026-04-13 14:26:51.964809','PAYMENT',3),
(108,191205.00,11031200.00,'2026-04-13 14:26:52.053369','Payment received from order #49',49,'SUCCESS','2026-04-13 14:26:52.053369','PAYMENT_RECEIVED',1),
(109,-196507.00,106942983.00,'2026-04-13 14:27:22.119767','Payment for order #50',50,'SUCCESS','2026-04-13 14:27:22.119767','PAYMENT',3),
(110,196507.00,11227707.00,'2026-04-13 14:27:22.145162','Payment received from order #50',50,'SUCCESS','2026-04-13 14:27:22.145162','PAYMENT_RECEIVED',1),
(111,-191205.00,11036502.00,'2026-04-13 14:29:27.319583','Refund for order #47',47,'SUCCESS','2026-04-13 14:29:27.319068','REFUND',1),
(112,191205.00,107134188.00,'2026-04-13 14:29:27.322213','Refund for order #47',47,'SUCCESS','2026-04-13 14:29:27.322213','REFUND',3),
(113,-191205.00,10845297.00,'2026-04-13 14:29:27.429310','Refund for order #48',48,'SUCCESS','2026-04-13 14:29:27.429310','REFUND',1),
(114,191205.00,107325393.00,'2026-04-13 14:29:27.430879','Refund for order #48',48,'SUCCESS','2026-04-13 14:29:27.430879','REFUND',3),
(115,-212411.00,107112982.00,'2026-04-13 14:30:14.982363','Payment for order #51',51,'SUCCESS','2026-04-13 14:30:14.981850','PAYMENT',3),
(116,212411.00,11057708.00,'2026-04-13 14:30:15.006734','Payment received from order #51',51,'SUCCESS','2026-04-13 14:30:15.006191','PAYMENT_RECEIVED',1),
(117,-212411.00,106900571.00,'2026-04-13 15:36:17.004373','Payment for order #52',52,'SUCCESS','2026-04-13 15:36:17.001582','PAYMENT',3),
(118,-191135.00,106709436.00,'2026-05-16 09:10:36.474740','Payment for order #53',53,'SUCCESS','2026-05-16 09:10:36.468337','PAYMENT',3),
(119,191135.00,11248843.00,'2026-05-16 09:10:36.852903','Payment received from order #53',53,'SUCCESS','2026-05-16 09:10:36.851819','PAYMENT_RECEIVED',1),
(120,-191135.00,106518301.00,'2026-05-16 09:41:11.662206','Payment for order #54',54,'SUCCESS','2026-05-16 09:41:11.656961','PAYMENT',3),
(121,191135.00,11439978.00,'2026-05-16 09:41:11.971583','Payment received from order #54',54,'SUCCESS','2026-05-16 09:41:11.970208','PAYMENT_RECEIVED',1),
(122,-191135.00,106327166.00,'2026-05-16 09:43:31.369799','Payment for order #55',55,'SUCCESS','2026-05-16 09:43:31.369239','PAYMENT',3),
(123,191135.00,11631113.00,'2026-05-16 09:43:31.433520','Payment received from order #55',55,'SUCCESS','2026-05-16 09:43:31.432723','PAYMENT_RECEIVED',1),
(124,-201702.00,106125464.00,'2026-05-16 09:45:03.928626','Payment for order #56',56,'SUCCESS','2026-05-16 09:45:03.927940','PAYMENT',3),
(125,201702.00,11832815.00,'2026-05-16 09:45:03.985087','Payment received from order #56',56,'SUCCESS','2026-05-16 09:45:03.984570','PAYMENT_RECEIVED',1),
(126,-191135.00,11641680.00,'2026-05-16 09:45:51.180117','Refund for order #53',53,'SUCCESS','2026-05-16 09:45:51.179709','REFUND',1),
(127,191135.00,106316599.00,'2026-05-16 09:45:51.197737','Refund for order #53',53,'SUCCESS','2026-05-16 09:45:51.197206','REFUND',3);
/*!40000 ALTER TABLE `wallet_transactions` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `wallets` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `balance` decimal(15,2) DEFAULT NULL,
  `user_id` bigint(20) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKsswfdl9fq40xlkove1y5kc7kv` (`user_id`)
) ENGINE=InnoDB AUTO_INCREMENT=47 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `wallets` WRITE;
/*!40000 ALTER TABLE `wallets` DISABLE KEYS */;
INSERT INTO `wallets` VALUES
(1,11641680.00,16),
(2,3151789.80,17),
(3,106316599.00,18),
(4,5608707.20,1),
(5,4691951.50,2),
(6,5000000.00,3),
(7,5000000.00,4),
(8,5272000.00,5),
(9,5000000.00,6),
(10,5000000.00,7),
(11,5000000.00,8),
(12,5000000.00,9),
(13,5000000.00,10),
(14,5000000.00,11),
(15,5000000.00,12),
(16,5000000.00,13),
(17,5000000.00,14),
(18,5000000.00,15),
(19,1000000.00,19),
(20,1000000.00,20),
(21,1000000.00,21),
(22,808825.00,22),
(23,1000000.00,23),
(24,1000000.00,24),
(25,1000000.00,25),
(26,1000000.00,26),
(27,1000000.00,27),
(28,1000000.00,28),
(29,1000000.00,29),
(30,1000000.00,30),
(31,1000000.00,31),
(32,1000000.00,32),
(33,3000000.00,33),
(34,3000000.00,34),
(35,3000000.00,35),
(36,3000000.00,36),
(37,3000000.00,37),
(38,3000000.00,38),
(39,3000000.00,39),
(40,3000000.00,40),
(41,3000000.00,41),
(42,3000000.00,42),
(43,3000000.00,43),
(44,3000000.00,44),
(45,3000000.00,45),
(46,3000000.00,46);
/*!40000 ALTER TABLE `wallets` ENABLE KEYS */;
UNLOCK TABLES;

CREATE DATABASE /*!32312 IF NOT EXISTS*/ `eatzy_communication_db` /*!40100 DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_uca1400_ai_ci */;

USE `eatzy_communication_db`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `chat_messages` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `is_read` bit(1) DEFAULT NULL,
  `message_content` text DEFAULT NULL,
  `message_type` varchar(255) DEFAULT NULL,
  `order_id` bigint(20) NOT NULL,
  `recipient_id` bigint(20) DEFAULT NULL,
  `sender_id` bigint(20) NOT NULL,
  `sender_type` varchar(255) DEFAULT NULL,
  `sent_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=20 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `chat_messages` WRITE;
/*!40000 ALTER TABLE `chat_messages` DISABLE KEYS */;
INSERT INTO `chat_messages` VALUES
(1,0x00,'Xin chào!','TEXT',51,NULL,18,'CUSTOMER','2026-04-14 13:57:28.211189'),
(2,0x00,'Xin chào!','TEXT',52,17,18,'CUSTOMER','2026-04-14 14:06:23.651168'),
(3,0x00,'Xin chào!','TEXT',52,17,18,'CUSTOMER','2026-04-14 14:17:14.618281'),
(4,0x00,'Hello','TEXT',52,18,17,'DRIVER','2026-04-14 14:18:55.290524'),
(5,0x00,'Xin chào!','TEXT',52,18,17,'DRIVER','2026-04-14 14:19:06.745285'),
(6,0x00,'Xin chào!','TEXT',50,33,18,'CUSTOMER','2026-04-14 14:27:02.411759'),
(7,0x00,'Xin chào!','TEXT',50,33,18,'CUSTOMER','2026-04-14 14:27:01.713766'),
(8,0x00,'Xin chào!','TEXT',52,17,18,'CUSTOMER','2026-04-14 14:27:20.776290'),
(9,0x00,'Xin chào!','TEXT',52,18,17,'DRIVER','2026-04-14 14:29:01.493312'),
(10,0x00,'Xin chào!','TEXT',52,18,17,'DRIVER','2026-04-14 14:29:22.303661'),
(11,0x00,'Xin chào!','TEXT',52,17,18,'CUSTOMER','2026-04-14 14:29:32.777063'),
(12,0x00,'Xin chào!','TEXT',52,17,18,'CUSTOMER','2026-04-14 14:29:59.971873'),
(13,0x00,'Xin chào!','TEXT',52,17,18,'CUSTOMER','2026-04-14 14:30:27.042952'),
(14,0x00,'Xin chào!','TEXT',52,17,18,'CUSTOMER','2026-04-14 14:30:33.035659'),
(15,0x00,'fdsf','TEXT',52,18,17,'DRIVER','2026-04-14 14:36:20.524058'),
(16,0x00,'Xin chào!','TEXT',49,NULL,18,'CUSTOMER','2026-04-14 14:38:25.438615'),
(17,0x00,'Xin chào!','TEXT',52,17,18,'CUSTOMER','2026-04-14 14:38:37.900399'),
(18,0x00,'fsdfsd','TEXT',52,17,18,'CUSTOMER','2026-04-14 14:38:54.710461'),
(19,0x00,'Xin chào!','TEXT',52,17,18,'CUSTOMER','2026-04-14 14:45:51.269445');
/*!40000 ALTER TABLE `chat_messages` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `flyway_schema_history` (
  `installed_rank` int(11) NOT NULL,
  `version` varchar(50) DEFAULT NULL,
  `description` varchar(200) NOT NULL,
  `type` varchar(20) NOT NULL,
  `script` varchar(1000) NOT NULL,
  `checksum` int(11) DEFAULT NULL,
  `installed_by` varchar(100) NOT NULL,
  `installed_on` timestamp NOT NULL DEFAULT current_timestamp(),
  `execution_time` int(11) NOT NULL,
  `success` tinyint(1) NOT NULL,
  PRIMARY KEY (`installed_rank`),
  KEY `flyway_schema_history_s_idx` (`success`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `flyway_schema_history` WRITE;
/*!40000 ALTER TABLE `flyway_schema_history` DISABLE KEYS */;
INSERT INTO `flyway_schema_history` VALUES
(1,'1','Owner-approved legacy adoption after restored-copy verification','BASELINE','Owner-approved legacy adoption after restored-copy verification',NULL,'root','2026-11-02 16:01:00',0,1);
/*!40000 ALTER TABLE `flyway_schema_history` ENABLE KEYS */;
UNLOCK TABLES;

CREATE DATABASE /*!32312 IF NOT EXISTS*/ `eatzy_interaction_db` /*!40100 DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_uca1400_ai_ci */;

USE `eatzy_interaction_db`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `event_outbox` (
  `attempts` int(11) NOT NULL,
  `published` bit(1) NOT NULL,
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `next_attempt_at` datetime(6) DEFAULT NULL,
  `published_at` datetime(6) DEFAULT NULL,
  `topic` varchar(80) NOT NULL,
  `message_key` varchar(120) DEFAULT NULL,
  `payload_type` varchar(180) NOT NULL,
  `payload` longtext NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_event_outbox_due` (`published`,`next_attempt_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `event_outbox` WRITE;
/*!40000 ALTER TABLE `event_outbox` DISABLE KEYS */;
/*!40000 ALTER TABLE `event_outbox` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `favorites` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `customer_id` bigint(20) NOT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_favorite_customer_restaurant` (`customer_id`,`restaurant_id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `favorites` WRITE;
/*!40000 ALTER TABLE `favorites` DISABLE KEYS */;
INSERT INTO `favorites` VALUES
(1,18,1),
(2,18,2);
/*!40000 ALTER TABLE `favorites` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `flyway_schema_history` (
  `installed_rank` int(11) NOT NULL,
  `version` varchar(50) DEFAULT NULL,
  `description` varchar(200) NOT NULL,
  `type` varchar(20) NOT NULL,
  `script` varchar(1000) NOT NULL,
  `checksum` int(11) DEFAULT NULL,
  `installed_by` varchar(100) NOT NULL,
  `installed_on` timestamp NOT NULL DEFAULT current_timestamp(),
  `execution_time` int(11) NOT NULL,
  `success` tinyint(1) NOT NULL,
  PRIMARY KEY (`installed_rank`),
  KEY `flyway_schema_history_s_idx` (`success`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `flyway_schema_history` WRITE;
/*!40000 ALTER TABLE `flyway_schema_history` DISABLE KEYS */;
INSERT INTO `flyway_schema_history` VALUES
(1,'1','Owner-approved legacy adoption after restored-copy verification','BASELINE','Owner-approved legacy adoption after restored-copy verification',NULL,'root','2026-11-02 16:01:06',0,1),
(2,'2','review pagination indexes','SQL','V2__review_pagination_indexes.sql',541445591,'root','2026-11-02 16:01:06',42,1);
/*!40000 ALTER TABLE `flyway_schema_history` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `reviews` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `comment` text DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `customer_id` bigint(20) NOT NULL,
  `order_id` bigint(20) NOT NULL,
  `rating` int(11) DEFAULT NULL,
  `reply` text DEFAULT NULL,
  `review_target` varchar(255) DEFAULT NULL,
  `target_name` varchar(255) DEFAULT NULL,
  `target_id` bigint(20) DEFAULT NULL,
  `version` bigint(20) DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_review_order_target` (`order_id`,`review_target`),
  KEY `idx_review_target` (`review_target`,`target_id`,`created_at`),
  KEY `idx_review_customer_created` (`customer_id`,`created_at`,`id`),
  KEY `idx_review_legacy_target_created` (`review_target`,`target_name`,`created_at`,`id`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `reviews` WRITE;
/*!40000 ALTER TABLE `reviews` DISABLE KEYS */;
INSERT INTO `reviews` VALUES
(1,'quá ngon','2026-05-02 03:48:18.255360',18,19,1,NULL,'restaurant','Bistro Ã‚u Láº¡c',NULL,0);
/*!40000 ALTER TABLE `reviews` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `scoring_inbox` (
  `received_at` datetime(6) DEFAULT NULL,
  `version` bigint(20) DEFAULT NULL,
  `id` varchar(64) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `scoring_inbox` WRITE;
/*!40000 ALTER TABLE `scoring_inbox` DISABLE KEYS */;
INSERT INTO `scoring_inbox` VALUES
('2026-11-04 15:47:48.394193',0,'01b09bf6d4beb2fb96acc3d613ec2fc7bc819b6bd8075600a05f327b1b3e6911'),
('2026-11-05 13:48:41.247589',0,'17a0e94ef1ec72f1bb7d8543cf90dc57f23a006d7d476a9fc5866b7f2b240324'),
('2026-11-05 13:42:11.059148',0,'5f504ac44a52d1fc7148955dec94734a7b7aeabe9fca640bcc40807ec0439e44'),
('2026-11-05 14:02:14.662755',0,'e6d629a01a28035d6e804647dc15fa8db18138384e396f2ec64972e39918cb45'),
('2026-11-05 14:02:02.427007',0,'e89d709d92435445085c8343799180cf096c0ced8465883ae9c46c7ec0e9c58d'),
('2026-11-05 14:18:27.603417',0,'f3d163b2e17092b7c83c136482ba68f6df08ed8c0af70a6d206c8fbeef0b5230');
/*!40000 ALTER TABLE `scoring_inbox` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `user_restaurant_scores` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `last_updated` datetime(6) DEFAULT NULL,
  `restaurant_id` bigint(20) NOT NULL,
  `score` int(11) NOT NULL,
  `user_id` bigint(20) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKl50quwfmpknmomkxkapthvals` (`user_id`,`restaurant_id`)
) ENGINE=InnoDB AUTO_INCREMENT=11 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `user_restaurant_scores` WRITE;
/*!40000 ALTER TABLE `user_restaurant_scores` DISABLE KEYS */;
INSERT INTO `user_restaurant_scores` VALUES
(1,'2026-01-22 16:22:08.667411',20,1,4),
(2,'2026-02-01 09:53:56.381888',400,1,18),
(3,'2026-02-16 03:40:15.115110',10,5,18),
(4,'2026-11-05 21:18:27.000000',5,-4,18),
(8,'2026-11-05 21:02:14.000000',5,4,17);
/*!40000 ALTER TABLE `user_restaurant_scores` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `user_type_scores` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `last_updated` datetime(6) DEFAULT NULL,
  `restaurant_type_id` bigint(20) NOT NULL,
  `score` int(11) NOT NULL,
  `user_id` bigint(20) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK15neru8d023sevfnaoh3e7ulx` (`user_id`,`restaurant_type_id`)
) ENGINE=InnoDB AUTO_INCREMENT=17 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `user_type_scores` WRITE;
/*!40000 ALTER TABLE `user_type_scores` DISABLE KEYS */;
INSERT INTO `user_type_scores` VALUES
(1,'2026-01-22 16:22:08.667411',1,10,4),
(2,'2026-02-01 09:53:56.381888',1,200,18),
(3,'2026-11-05 21:18:27.000000',2,11,18),
(4,'2026-11-05 21:18:27.000000',4,11,18),
(11,'2026-11-05 21:02:14.000000',2,4,17),
(12,'2026-11-05 21:02:14.000000',4,4,17);
/*!40000 ALTER TABLE `user_type_scores` ENABLE KEYS */;
UNLOCK TABLES;

CREATE DATABASE /*!32312 IF NOT EXISTS*/ `eatzy_system_config_db` /*!40100 DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_uca1400_ai_ci */;

USE `eatzy_system_config_db`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `flyway_schema_history` (
  `installed_rank` int(11) NOT NULL,
  `version` varchar(50) DEFAULT NULL,
  `description` varchar(200) NOT NULL,
  `type` varchar(20) NOT NULL,
  `script` varchar(1000) NOT NULL,
  `checksum` int(11) DEFAULT NULL,
  `installed_by` varchar(100) NOT NULL,
  `installed_on` timestamp NOT NULL DEFAULT current_timestamp(),
  `execution_time` int(11) NOT NULL,
  `success` tinyint(1) NOT NULL,
  PRIMARY KEY (`installed_rank`),
  KEY `flyway_schema_history_s_idx` (`success`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `flyway_schema_history` WRITE;
/*!40000 ALTER TABLE `flyway_schema_history` DISABLE KEYS */;
INSERT INTO `flyway_schema_history` VALUES
(1,'1','Owner-approved legacy adoption after restored-copy verification','BASELINE','Owner-approved legacy adoption after restored-copy verification',NULL,'root','2026-11-02 16:01:12',0,1);
/*!40000 ALTER TABLE `flyway_schema_history` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8mb4 */;
CREATE TABLE `system_configuration` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `config_key` varchar(255) DEFAULT NULL,
  `config_value` text DEFAULT NULL,
  `description` text DEFAULT NULL,
  `last_updated_by` bigint(20) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK9f5ig4gsn7vy76rxoxnduvo26` (`config_key`)
) ENGINE=InnoDB AUTO_INCREMENT=14 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

LOCK TABLES `system_configuration` WRITE;
/*!40000 ALTER TABLE `system_configuration` DISABLE KEYS */;
INSERT INTO `system_configuration` VALUES
(1,'RESTAURANT_COMMISSION_RATE','15','Tỉ lệ hoa hồng sàn thu của Quán (0.15 = 15%)',16,'2026-01-22 16:17:15.497460'),
(2,'DRIVER_COMMISSION_RATE','20','Tỉ lệ hoa hồng sàn thu từ phí ship của Tài xế (0.20 = 20%)',16,'2026-01-22 16:17:15.497460'),
(3,'DELIVERY_BASE_FEE','15000','Phí ship cơ bản (VND)',16,'2026-01-22 16:17:15.497460'),
(4,'DELIVERY_BASE_DISTANCE','3','Khoảng cách áp dụng phí cơ bản (km)',16,'2026-01-22 16:17:15.497460'),
(5,'DELIVERY_PER_KM_FEE','5000','Phí ship cộng thêm cho mỗi km tiếp theo (VND)',16,'2026-01-22 16:17:15.497460'),
(6,'DELIVERY_MIN_FEE','10000','Phí ship tối thiểu (VND)',16,'2026-01-22 16:17:15.497460'),
(7,'DRIVER_SEARCH_RADIUS_KM','5','Bán kính tìm kiếm tài xế xung quanh quán (km)',16,'2026-01-22 16:17:15.497460'),
(8,'DRIVER_ACCEPT_TIMEOUT_SEC','30','Thời gian tối đa để tài xế quyết định nhận đơn (giây)',16,'2026-01-22 16:17:15.497460'),
(9,'MAX_RESTAURANT_DISTANCE_KM','20','Khoảng cách tối đa khách được phép đặt hàng (km)',16,'2026-01-22 16:17:15.497460'),
(10,'RESTAURANT_RESPONSE_TIMEOUT_MINUTES','15','Tự động hủy đơn nếu quán không xác nhận sau X phút',16,'2026-01-22 16:17:15.497460'),
(11,'DRIVER_ASSIGNMENT_TIMEOUT_MINUTES','30','Tự động hủy đơn nếu không tìm thấy tài xế sau X phút',16,'2026-01-22 16:17:15.497460'),
(12,'SUPPORT_HOTLINE','19001234','Số điện thoại tổng đài hỗ trợ',16,'2026-01-22 16:17:15.497460'),
(13,'MAINTENANCE_MODE','false','Trạng thái bảo trì hệ thống (true/false)',16,'2026-01-22 16:17:15.497460');
/*!40000 ALTER TABLE `system_configuration` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

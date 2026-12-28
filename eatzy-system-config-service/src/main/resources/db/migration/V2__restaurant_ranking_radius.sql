-- Bán kính xếp hạng quán trước đây viết thẳng trong code. Giữ nguyên giá trị nếu quản trị đã tạo dòng này.
INSERT INTO system_configuration (config_key, config_value, description, updated_at)
SELECT 'RESTAURANT_RANKING_RADIUS_KM', '10', 'Chỉ hiện quán trong bán kính này quanh khách (km)', UTC_TIMESTAMP(6)
WHERE NOT EXISTS (SELECT 1 FROM system_configuration WHERE config_key = 'RESTAURANT_RANKING_RADIUS_KM');

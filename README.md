# Clinic Ad Inserter v1.3 (Full Dynamic Clip + Random + Auto Sync)

- **Phát hết trọn vẹn mọi độ dài clip:** Dù thư mục quảng cáo có clip dài 10 giây, 30 giây hay 4 phút, app luôn đợi sự kiện `Player.STATE_ENDED` từ ExoPlayer rồi mới chuyển về SmartTube.
- **Khóa bộ đếm thông minh (`isAdPlaying`):** Đồng hồ 3 phút chỉ bắt đầu đếm lại SAU KHI clip quảng cáo trước đã phát xong và SmartTube đã chạy tiếp, tuyệt đối không bị cắt ngang giữa chừng.
- **Chống treo an toàn:** Tự động đọc độ dài thực tế của video (`player.duration`) để đặt giới hạn chống treo động (`độ dài thật + 15 giây`) và tự bỏ qua nếu gặp file lỗi (`onPlayerError`), đảm bảo TV không bao giờ đứng màn hình đen.

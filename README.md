# ล่ากระสือ 3D (Native Java)
โปรเจกต์ Android Game Activity แบบ Native Java (ไม่ผ่าน WebView)
- หน้าจอแนวนอนเต็มจอ (Immersive Landscape)
- ฉากป่ากลางคืนมีดาว ทางดิน กรวยไฟหน้ารถไถเดินตามพร้อมพ่วงไม้ กระสือเรืองแสงสีเขียว/แดง และผีกระหัง
- ปุ่มควบคุม: จอยซ้าย, ยิง L, ยิง R, รีโหลด, ลงรถ/ขึ้นรถ, คราฟของ, เปิด/ปิดเสียง
- ระบบเสียง `SoundManager.java` (`SoundPool` + `MediaPlayer`) โหลดไฟล์จาก `assets/sfx/` รวมเสียงกระสือโทนผู้หญิง 2 แบบ (`krasue_female_1.wav`, `krasue_female_2.wav`)

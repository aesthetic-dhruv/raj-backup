# RajBackup

**Dukaan-style OTG phone-to-phone backup, bina root, bina internet.**

Customer ka phone OTG cable se apne phone (Raj ke phone) se lagao, photo/video/document ka backup apne phone me lo, customer ka phone reset karo, phir wahi backup OTG cable se wapas uske phone me daal do.

- App naam: **RajBackup**
- Package: `com.raj.rajbackup`
- Version: **1.0.0**
- Download: [Nightly APK (RajBackup.apk)](https://github.com/aesthetic-dhruv/raj-backup/releases/download/nightly/RajBackup.apk)

## Kaise kaam karta hai

1. OTG cable se customer phone apne phone se lagao. OTG pendrive / memory card bhi chalega.
2. Customer phone **unlock** karke **File Transfer / Transfer files** allow karo.
3. RajBackup me **Backup Lo** dabao, customer ka naam likho.
4. Android ka system folder picker khulega - usme customer phone (MTP device) ya pendrive ka storage chuno.
5. App photo, video, audio, document (pdf/doc/xls/ppt/txt), `.vcf` contacts file aur WhatsApp Media jaise folders ki media files copy karega. `DCIM`, `Pictures`, `Movies`, `Download`, `Documents` sab cover honge kyunki poora storage scan hota hai.
6. Backup apne phone me yahan save hota hai (exact path app me dikhta hai):
   `Android/data/com.raj.rajbackup/files/RajBackup/<customer-naam>-<date-time>/`
   Har backup me `manifest.txt` aur `manifest.json` banta hai - date, file count, total size, skip/fail count ke saath.
7. Reset ke baad customer phone phir OTG se lagao, unlock karke File Transfer allow karo.
8. **Restore Karo** dabao, saved backup list se chuno (ya pendrive/dusri jagah se backup folder chuno), phir picker me customer phone ka storage chuno. Files wahi folder structure me wapas jayengi. Jo file pehle se hai wo **skip** hogi, overwrite nahi hogi.

Progress screen par live dikhta hai: kitni files copy hui, kitne MB hue, kitni skip/fail hui, abhi kaunsi file chal rahi hai. **Roko (Cancel)** button bhi hai.

## Sach baat - limits (honest gaps)

- **Photo, video, document, file backup hoga. App data aur WhatsApp chat bina root nahi aayega.** Reset se pehle WhatsApp backup (Google Drive / local) alag se check kar lo.
- Contacts V1 me direct nahi aate. Customer phone se contacts `.vcf` file export kar lo - wo document ki tarah backup me aa jayegi. Direct contacts backup V2 ka kaam hai.
- Koi PIN ya encryption V1 me **nahi** hai. Backup plain files me rehta hai, isliye kaam ho jate hi **customer ke saamne backup delete kar do**.
- Customer phone picker me dikhega ya nahi, ye us phone par depend karta hai: phone unlock hona chahiye, File Transfer allow hona chahiye, aur kuch phones me USB mode manually badalna padta hai. Har phone par ek baar test karna zaroori hai.
- `Android/data`, `Android/obb`, cache aur hidden system folders jaan-bujh kar skip hote hain.
- Badi files streaming se copy hoti hain, koi chhota size limit nahi hai. Lekin apne phone me khaali jagah honi chahiye.

## Privacy

- Koi internet nahi, koi account nahi, koi analytics nahi. App ke manifest me internet permission hi nahi hai.
- Koi broad storage permission nahi mangi jati. Saara file access Android ke system folder picker (Storage Access Framework) se hota hai - jo folder tum chunte ho, sirf wahi app ko milta hai.
- **Customer ki permission zaroori hai.** Backup sirf uske saamne, uski marzi se lo.
- Kaam khatm hote hi backup customer ke saamne delete kar do.

## Install kaise karein

1. Upar wale link se `RajBackup.apk` download karo (ya GitHub Releases me `nightly` release kholo).
2. APK par tap karo. Android "unknown app" ki permission mange to browser/files app ko allow karo.
3. Install karke RajBackup kholo. Pehle apne dusre phone ya pendrive se ek chhota test backup + restore karke dekho.

## Build

GitHub Actions (`.github/workflows/raj-backup-nightly.yml`) har `main` push par JDK 17 se `assembleDebug` build karta hai aur `nightly` prerelease me `RajBackup.apk` publish/update karta hai. Kotlin, single `MainActivity`, minimal dependency (sirf `androidx.documentfile`).

## V2 ideas

- Direct contacts backup (permission ke saath) aur `.vcf` import help
- PIN / encryption for saved backups
- Backup list me size/date dikhana aur app ke andar se delete button
- Free-space check backup shuru hone se pehle
- App icon aur Hindi/English language toggle

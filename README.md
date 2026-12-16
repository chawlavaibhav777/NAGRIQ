# NAGRIQ (नागरिक / ਨਾਗਰਿਕ)
### Citizen Services & Smart Queue Portal — Government Offices of Haryana & Punjab

---

## 📌 Project Overview
**NAGRIQ** is an e-governance citizen facilitation portal dedicated to the states of **Haryana** and **Punjab**. Its core purpose is to provide:
1. **Descriptions of Haryana and Punjab** governance ecosystems, administrative district networks, and official citizen charters.
2. **Comprehensive descriptions of government services** for both states, including statutory service delivery timelines (Right to Service Act), government & facilitation fees, required/optional documents, eligibility criteria, and step-by-step application procedures.
3. **Appointment Booking & Token Queue Management** connecting citizens directly to local district offices (Antyodaya SARAL Kendras, Sewa Kendras, RTAs, and Tehsils).

---

## 🏛️ States Covered & Citizen Services

### 🌾 State of Haryana (हरियाणा)
- **Capital:** Chandigarh (Joint) | **Districts:** 22
- **Key Portals:** Antyodaya SARAL Haryana (`saralharyana.gov.in`), Parivar Pehchan Patra (PPP / Family ID), Jamabandi Land Records (`jamabandi.nic.in`), e-Disha.
- **Key Services Included:**
  - Scheduled Caste (SC) / Backward Class (BC) Certificate
  - Resident / Domicile Certificate
  - Income & Asset Certificate (EWS & General)
  - Permanent Driving License (New / Renewal) & Driving Test (ADTT)
  - Land / Property Deed Registration & Nakal Jamabandi
  - New Smart Ration Card / Member Addition (PPP integrated)
  - Police Clearance Certificate (PCC) & Character Verification
  - Marriage Registration Certificate

### 🚜 State of Punjab (ਪੰਜਾਬ)
- **Capital:** Chandigarh (Joint) | **Districts:** 23
- **Key Portals:** e-Sewa Punjab (`esewa.punjab.gov.in`), Punjab Land Records Society (PLRS `plrs.org.in`), SAANJH Punjab Police Portal (`saanjh.punjabpolice.gov.in`), Parivahan Punjab.
- **Key Services Included:**
  - Scheduled Caste (SC) / Backward Class (BC) Certificate
  - Punjab Residence / Domicile Certificate
  - Income & Asset Certificate
  - Automated Driving Test & Permanent DL (ADTT)
  - PLRS Land Fard / Jamabandi & Sale Deed Registration
  - Punjab Police SAANJH Character Verification & PCC
  - Senior Citizen Identity Card
  - Rural Area Certificate

---

## ⚙️ Backend Architecture (Pure Java + JDBC)
The backend is built strictly using **standard Java and JDBC** with **zero heavy frameworks**:
- **`Main.java`**: Embedded HTTP server (`com.sun.net.httpserver.HttpServer`) on port `8080` with a 16-thread executor pool and static asset dispatcher.
- **`DB.java`**: Complete **JDBC Database Manager** using `java.sql.*` (`Connection`, `DriverManager`, `PreparedStatement`, `Statement`, `ResultSet`). Auto-creates SQL tables (`services`, `offices`, `bookings`) and provides resilient auto-fallback to standalone in-memory mode if MySQL is offline.
- **`Models.java`**: Domain entities (`GovtService`, `GovtOffice`, `Slot`, `Booking`, `QueueStatus`) and lightweight, zero-dependency `JsonUtil`.
- **`Repositories.java`**: High-performance repositories managing state, search filters, and queue lifecycle.
- **`ApiHandlers.java`**: REST API endpoints for `/api/services`, `/api/offices`, `/api/slots/available`, `/api/bookings`, `/api/queue`, and `/api/stats`.
- **`schema.sql`**: Full MySQL DDL table definition script.

---

## 🚀 How to Run

### Windows:
Double-click or run from command prompt:
```cmd
run.bat
```
*(Or compile manually with `build.bat`)*

### Linux / macOS:
```bash
chmod +x build.sh run.sh
./run.sh
```

### Access in Browser:
Once started, open your web browser and navigate to:
```
http://localhost:8080/
```

---

## 🗄️ Database Setup (Optional MySQL)
By default, NAGRIQ runs out-of-the-box in standalone mode. To connect to a live MySQL database:
1. Ensure MySQL is running on `localhost:3306`.
2. *(Optional)* Import `schema.sql` into MySQL Workbench or via CLI:
   ```bash
   mysql -u root -p < schema.sql
   ```
3. Start NAGRIQ. It will automatically detect MySQL, establish the JDBC connection, and persist bookings directly to the `nagriq_db` database!

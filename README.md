# FaMa POS

<p align="center">
  <strong>Sistema de Punto de Venta e Inventario para Farmacia / Pharmacy Point of Sale &amp; Inventory System</strong>
</p>

<p align="center">
  <a href="#-español">Español</a> •
  <a href="#-english">English</a>
</p>

<p align="center">
  <img alt="Java 21" src="https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white" />
  <img alt="Spring Boot 3.3.3" src="https://img.shields.io/badge/Spring%20Boot-3.3.3-6DB33F?logo=springboot&logoColor=white" />
  <img alt="JavaFX 21" src="https://img.shields.io/badge/JavaFX-21-007396" />
  <img alt="PostgreSQL" src="https://img.shields.io/badge/PostgreSQL-Database-4169E1?logo=postgresql&logoColor=white" />
  <img alt="Linux" src="https://img.shields.io/badge/OS-Linux-FCC624?logo=linux&logoColor=black" />
  <img alt="ESC/POS" src="https://img.shields.io/badge/Hardware-ESC%2FPOS-4B5563" />
</p>

---

## 🇲🇽 Español

### Descripción General

**FaMa POS** es una aplicación de escritorio de Punto de Venta (POS) e inventario diseñada específicamente para la operación diaria de farmacias pequeñas (*Farmacia Manuel*). Está pensada para ejecutarse en **equipos con Linux**, con el propósito de apoyar a farmacias independientes a **aprovechar computadoras antiguas o de bajos recursos** para digitalizar e impulsar su negocio sin necesidad de invertir en licencias ni hardware costoso.

Combina la robustez de **Spring Boot** y **PostgreSQL** con una interfaz gráfica ágil en **JavaFX**, soporte para lectores de código de barras, impresoras térmicas ESC/POS, apertura de cajón de dinero y herramientas de análisis financiero.

---

### Características Principales

- **Autenticación y Control de Sesión**
  - Acceso mediante usuario y contraseña almacenados en base de datos.
  - Modal de configuración de sesión para actualizar credenciales de operador, cerrar sesión o salir del sistema.

- **Punto de Venta (Caja)**
  - Escaneo rápido mediante lector de código de barras (agregado automático con `Enter`) y reloj en tiempo real.
  - Carrito de compras con código, producto, cantidad, precio, laboratorio, categoría y desglose de **compuestos activos y gramaje**.
  - Validación automática de inventario: bloquea la venta de productos inactivos/descontinuados o sin existencias y evita exceder el stock disponible.
  - Cobro en **Efectivo** o **Tarjeta** con cálculo de cambio, apertura automática del cajón de dinero e impresión opcional de comprobante térmico.

- **Almacén e Inventario**
  - Alta, edición y consulta de productos farmacéuticos (código de barras, nombre, categoría, laboratorio, compuestos y gramajes, stock, umbral mínimo, fecha de caducidad próxima, costo, precio al público y estado).
  - Búsqueda en tiempo real por nombre, código de barras, categoría o laboratorio.
  - Filtros rápidos de alerta: **Caducidad** (productos que vencen en las próximas 3 semanas) y **Stock** (productos en o por debajo de su umbral mínimo).
  - Baja lógica (`Cambiar Estado`) para proteger la integridad histórica de ventas y eliminación física protegida con contraseña.
  - Exportación del inventario visible/filtrado a **CSV**.

- **Historial de Tickets**
  - Búsqueda por folio (ID) o rango de fechas con accesos rápidos (*Hoy, Semana, Mes, Año*).
  - Vista de detalle por ticket con reimpresión de comprobante, **reembolsos** (restaura automáticamente existencias al inventario) y eliminación protegida.
  - Exportación a **CSV** tanto del listado de tickets como del detalle completo de ventas por producto.

- **Resumen de Ventas y Análisis Financiero**
  - Tarjetas de KPIs en vivo: **Ventas de Hoy** (con conteo de tickets), **Semana Actual**, **Mes Anterior** y **Utilidad Estimada** del rango seleccionado (*ingresos menos costo de compra*).
  - Tabla dinámica (matriz pivote) configurable por agrupación (*Por Producto, Por Laboratorio, Por Categoría*) y métrica (*Piezas Vendidas, Ingresos ($), Ganancia Estimada ($)*), ajustando columnas automáticamente por día o por mes según el período.
  - Filtros combinados por fechas, laboratorio, categoría y texto libre, con exportación de la matriz a **CSV**.

- **Integración de Hardware y Despliegue en Linux**
  - Impresión térmica **ESC/POS** y apertura de cajón de dinero mediante escritura directa en `/dev/usb/lp0` en Linux con respaldo automático a cola **CUPS**.
  - Scripts automatizados en [`deploy/`](deploy/) para instalación en Linux (LMDE 7 / Debian), permisos `udev` para impresora USB, accesos directos de escritorio y respaldos diarios automáticos de PostgreSQL con `cron`.

---

### Capturas de Pantalla

#### Inicio de Sesión
![Vista de Inicio de Sesión](docs/screenshots/login-view.png)

#### Punto de Venta (Vista Principal)
![Vista Principal de Ventas](docs/screenshots/main-view.png)

#### Almacén e Inventario
![Vista de Almacén](docs/screenshots/warehouse-view.png)

#### Historial de Tickets
![Vista de Historial](docs/screenshots/history-view.png)

#### Resumen de Ventas y Análisis Financiero
![Vista de Resumen Financiero](docs/screenshots/summary-view.png)

---

### Stack Tecnológico

| Capa | Tecnología |
| :--- | :--- |
| Lenguaje | Java 21 |
| Framework Backend / DI | Spring Boot 3.3.3, Spring Data JPA |
| Interfaz Gráfica | JavaFX 21 (Controls, FXML) + JavaFX Weaver 2.0.1 |
| Base de Datos | PostgreSQL |
| Periféricos | ESC/POS directo (`/dev/usb/lp0`) + `javax.print` (CUPS) |
| Compilación | Apache Maven (`mvnw`) |

---

### Estructura del Proyecto

```text
famapos/
├── src/
│   └── main/
│       ├── java/com/van_uber/famapos/
│       │   ├── controller/   # Controladores JavaFX (Login, Ventas, Almacén, Historial, Resumen y modales)
│       │   ├── domain/       # Entidades JPA (Product, Ticket, Comprar, CompuestoGramaje, Operator, PivotRow)
│       │   ├── repository/   # Repositorios Spring Data JPA
│       │   ├── service/      # Lógica de análisis (SummaryService) y hardware ESC/POS (TicketPrinterService)
│       │   └── DatabaseMigrationConfig.java
│       └── resources/
│           ├── application.yaml
│           ├── com/van_uber/famapos/controller/  # Vistas FXML y hojas de estilo CSS
│           ├── database/Provisional.sql          # Esquema SQL inicial
│           └── images/
├── deploy/                   # Scripts de instalación, base de datos, respaldos y guía de despliegue
├── docs/screenshots/         # Capturas de pantalla de la aplicación
└── pom.xml
```

---

### Instalación y Ejecución Rápida

#### Requisitos previos
- **Linux** (recomendado para producción; probado en distribuciones basadas en Debian como **LMDE 7**, ideal para reutilizar equipos antiguos)
- **JDK 21**
- **PostgreSQL**
- **Maven** (o usar el wrapper `./mvnw` incluido)

#### 1. Configurar la base de datos
Crea la base de datos PostgreSQL y carga el esquema ubicado en [`src/main/resources/database/Provisional.sql`](src/main/resources/database/Provisional.sql) (o utiliza [`deploy/setup_database.sh`](deploy/setup_database.sh)).

#### 2. Configurar la conexión
Ajusta los parámetros de conexión (host, puerto, usuario y contraseña) en [`src/main/resources/application.yaml`](src/main/resources/application.yaml).

#### 3. Ejecutar en modo desarrollo
```bash
./mvnw spring-boot:run
```

#### 4. Empaquetar para producción
```bash
./mvnw clean package
```

Para instalar la aplicación en producción en Linux (acceso directo, reglas `udev` para impresora térmica y respaldos automáticos diarios), consulta la guía completa en [`deploy/GUIA_DESPLIEGUE.md`](deploy/GUIA_DESPLIEGUE.md).

---

## 🇺🇸 English

### Overview

**FaMa POS** is a desktop Point of Sale (POS) and inventory management application built specifically for small pharmacies (*Farmacia Manuel*). It is designed to run on **Linux** machines so small, independent pharmacies can **repurpose older or modest hardware** to modernize and grow their business without paying for expensive software licenses or new equipment.

It combines **Spring Boot** and **PostgreSQL** with a responsive **JavaFX** desktop interface, supporting barcode scanners, ESC/POS thermal receipt printers, cash drawers, and built-in financial analytics.

---

### Key Features

- **Authentication & Session Management**
  - Database-backed operator login screen.
  - Session settings modal to update operator credentials, log out, or exit the application.

- **Point of Sale (Checkout)**
  - Barcode scanner ready (auto-adds items on `Enter`) with a live date/time display.
  - Shopping cart showing barcode, product name, quantity, price, laboratory, category, and **active compounds & dosages**.
  - Automatic stock enforcement: prevents selling discontinued/inactive or out-of-stock products and caps quantities at available stock.
  - **Cash** and **Card** checkout flows with change calculation, automatic cash drawer trigger, and optional thermal receipt printing.

- **Warehouse & Inventory Management**
  - Full CRUD for pharmaceutical products (barcode, name, category, laboratory, active compounds & dosages, available units, low-stock threshold, nearest expiration date, cost, retail price, and active status).
  - Real-time search by name, barcode, category, or laboratory.
  - One-click alert filters: **Expiration** (products expiring within 3 weeks) and **Low Stock** (products at or below their configured threshold).
  - Soft deactivation (`Cambiar Estado`) to preserve historical sales records, plus password-protected permanent deletion.
  - Export visible/filtered inventory to **CSV**.

- **Sales & Receipt History**
  - Filter receipts by Folio (ID) or date range with quick presets (*Today, Week, Month, Year*).
  - Ticket detail modal supporting receipt reprinting, **refunds** (automatically restores stock to inventory), and password-protected deletion.
  - Export filtered receipts or full item-level sales breakdowns to **CSV**.

- **Sales Summary & Financial Analytics**
  - Live KPI cards: **Today's Sales** (with ticket count), **Current Week**, **Previous Month**, and **Estimated Profit** for the selected range (*revenue minus purchase cost*).
  - Dynamic pivot table grouped by **Product**, **Laboratory**, or **Category** across metrics (**Units Sold**, **Revenue ($)**, **Estimated Profit ($)**), automatically switching between daily and monthly columns based on range length.
  - Combined filters for date range, laboratory, category, and quick text search, plus **CSV matrix export**.

- **Hardware Integration & Linux Deployment**
  - **ESC/POS** thermal receipt printing and cash drawer opening via direct Linux USB device output (`/dev/usb/lp0`) with automatic **CUPS** fallback.
  - Automated Linux deployment scripts in [`deploy/`](deploy/) (tested on LMDE 7 / Debian-based systems), including `udev` USB printer permissions, desktop/menu shortcuts, database setup, and scheduled daily PostgreSQL backups via `cron`.

---

### Screenshots

#### Login View
![Login View](docs/screenshots/login-view.png)

#### Main POS / Checkout View
![Main POS View](docs/screenshots/main-view.png)

#### Warehouse & Inventory View
![Warehouse View](docs/screenshots/warehouse-view.png)

#### Sales History View
![Sales History View](docs/screenshots/history-view.png)

#### Sales Summary & Financial Analytics View
![Sales Summary View](docs/screenshots/summary-view.png)

---

### Tech Stack

| Layer | Technology |
| :--- | :--- |
| Language | Java 21 |
| Backend / DI | Spring Boot 3.3.3, Spring Data JPA |
| Desktop UI | JavaFX 21 (Controls, FXML) + JavaFX Weaver 2.0.1 |
| Database | PostgreSQL |
| Peripherals | Direct ESC/POS (`/dev/usb/lp0`) + `javax.print` (CUPS) |
| Build Tool | Apache Maven (`mvnw`) |

---

### Project Structure

```text
famapos/
├── src/
│   └── main/
│       ├── java/com/van_uber/famapos/
│       │   ├── controller/   # JavaFX controllers (Login, Sales, Inventory, History, Summary & modals)
│       │   ├── domain/       # JPA entities (Product, Ticket, Comprar, CompuestoGramaje, Operator, PivotRow)
│       │   ├── repository/   # Spring Data JPA repositories
│       │   ├── service/      # Analytics engine (SummaryService) & ESC/POS hardware (TicketPrinterService)
│       │   └── DatabaseMigrationConfig.java
│       └── resources/
│           ├── application.yaml
│           ├── com/van_uber/famapos/controller/  # FXML views & CSS stylesheets
│           ├── database/Provisional.sql          # Initial SQL schema
│           └── images/
├── deploy/                   # Linux installation, database setup, backup scripts & deployment guide
├── docs/screenshots/         # Application screenshots
└── pom.xml
```

---

### Quick Start

#### Prerequisites
- **Linux** (recommended for production; tested on Debian-based distros such as **LMDE 7**, making it ideal for repurposing older hardware)
- **JDK 21**
- **PostgreSQL**
- **Maven** (or use the bundled `./mvnw` wrapper)

#### 1. Set up the database
Create the PostgreSQL database and load the schema from [`src/main/resources/database/Provisional.sql`](src/main/resources/database/Provisional.sql) (or run [`deploy/setup_database.sh`](deploy/setup_database.sh)).

#### 2. Configure database credentials
Update the datasource URL, port, username, and password in [`src/main/resources/application.yaml`](src/main/resources/application.yaml).

#### 3. Run in development mode
```bash
./mvnw spring-boot:run
```

#### 4. Build for production
```bash
./mvnw clean package
```

For full production deployment instructions on Linux (desktop launcher, USB thermal printer `udev` rules, and daily automated database backups), see [`deploy/GUIA_DESPLIEGUE.md`](deploy/GUIA_DESPLIEGUE.md).

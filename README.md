<img width="1344" height="756" alt="image" src="https://github.com/user-attachments/assets/4443e2c5-2c66-4031-962c-9c49ec57f86f" />



# CRED-APP

Aplicación Android desarrollada en Kotlin/Gradle para la gestión y evaluación en el marco de **CRED** (Control de Crecimiento y Desarrollo), incluyendo módulos de antropometría y evaluación del desarrollo infantil (EDI).

## 📋 Normas técnicas y fuentes oficiales (MINSA / OMS)

La lógica clínica, los cálculos antropométricos, la evaluación del desarrollo infantil y el registro de información de **CrediApp** están alineados con los siguientes documentos normativos vigentes del Ministerio de Salud del Perú (MINSA) y estándares internacionales:

### Crecimiento y Desarrollo (CRED)
* **NTS N° 238-MINSA/DGIESP-2025** — *Norma Técnica de Salud para el Control de Crecimiento y Desarrollo del Niño* (0 hasta los 11 años, 11 meses y 29 días).
* **NTS N° 137-MINSA/2017/DGIESP** (R.M. N° 537-2017/MINSA) — *Norma Técnica de Salud para el Control del Crecimiento y Desarrollo de la Niña y el Niño Menores de Cinco Años* (referencia histórica y criterios de evaluación del desarrollo con **EEDP** de 0 a 24 meses y **TEPSI** de 2 a 5 años).

### Valoración Nutricional Antropométrica
* **R.M. N° 034-2024/MINSA** — *Guía Técnica para la Valoración Nutricional Antropométrica de la Niña y el Niño de 0 a 11 Años*.
* **Patrones de Crecimiento Infantil de la OMS (Z-scores)** — Curvas y desviaciones estándar para Peso/Edad, Talla/Edad, Peso/Talla e IMC/Edad.

### Prevención y Control de la Anemia
* **NTS N° 213-MINSA/DGIESP-2024** (R.M. N° 251-2024-MINSA) — *Norma Técnica de Salud: Prevención y control de la anemia por deficiencia de hierro en el niño y la niña, adolescentes, mujeres en edad fértil, gestantes y puérperas* (incluye criterios de ajuste de hemoglobina por altitud según directrices OMS 2024).
* **Manual de Registro y Codificación HIS (MINSA, 2024)** — *Prevención y control de la anemia por deficiencia de hierro* para el registro estandarizado de prestaciones y dosis de suplementación.

## 📁 Estructura del repositorio

- `aplicación/`: Código fuente principal de la aplicación.
- `gradle/`: Configuración y wrapper de Gradle.
- `público/`: Recursos públicos o estáticos.
- `build.gradle.kts` / `settings.gradle.kts` / `gradle.properties`: Archivos de configuración de compilación con Gradle Kotlin DSL.
- `.env.example`: Plantilla de variables de entorno necesarias para el proyecto.
- `metadata.json`: Metadatos del proyecto.

### Documentación y auditorías incluidas
- `INFORMA_AUDITORÍA_FASE5.md` — Informe de auditoría (Fase 5).
- `INFORMA_VERIFICACION_EDAD_NO_VERIFICABLE.md` — Informe de verificación para casos de edad no verificable.
- `MATRIZ_HALLAZGOS_FASE5.md` — Matriz de hallazgos de la Fase 5.
- Paquetes comprimidos de respaldo/evidencia:
  - `CRED_EDI_Antropometria_1_0_POST_MEDIO04_LOTE4.zip`
  - `auditoria_edi_fase5_ligera.zip`
  - `verificación_edad_no_verificable_ligera.zip`

## 🛠️ Requisitos previos

- **Android Studio** (versión reciente compatible con Gradle Kotlin DSL)
- **JDK** configurado según `gradle.properties`
- Dispositivo o emulador Android

## 🚀 Instalación y ejecución

1. Clona este repositorio:
   ```bash
   git clone [https://github.com/Jey2121/CRED-APP.git](https://github.com/Jey2121/CRED-APP.git)

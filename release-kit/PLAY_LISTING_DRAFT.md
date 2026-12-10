# PDF Unifier — Play Store listing draft (P2, NOT APPROVED)

**Source-only provenance:** `riccardopinato/PDF-Unifier@dd3bf82a6365780199f17af0a7ee4eafcb4569aa`. Based on `app/src/main/java/com/example/MainActivity.kt`, `PdfEngine.kt`, `PdfCompression.kt`, `PdfReaderActivity.kt`, `app/build.gradle.kts` and `app/src/main/AndroidManifest.xml`. This is editorial preparation, **not** release QA, legal approval or a claim that documents never leave the device.

**Status:** `SOURCE_ONLY_STORE_LISTING_DRAFT`. No official listing, public policy, real Play AAB, signing or device test is certified.

## Italiano

- Titolo: PDF Unifier
- Descrizione breve: Unisci PDF, estrai pagine, ruota e converti immagini in PDF.

### Descrizione completa (bozza)

PDF Unifier raccoglie in un'unica app Android alcuni strumenti per lavorare sui documenti PDF.

Seleziona più documenti e uniscili in un nuovo PDF. Puoi scegliere un intervallo di pagine da estrarre, convertire immagini in PDF oppure ruotare le pagine di un documento. Sono presenti anche opzioni di compressione, un lettore PDF e strumenti di ricerca nel documento.

Salva una copia tramite la selezione file di Android oppure condividi il documento risultante con un'altra app. Alcune operazioni potrebbero richiedere più tempo per file grandi o protetti.

Le funzioni disponibili e la compatibilità vanno confermate sulla versione Android effettivamente distribuita.

## English

- Title: PDF Unifier
- Short description: Merge PDFs, extract pages, rotate files and turn images into PDFs.

### Full description (draft)

PDF Unifier brings together practical PDF document tools in one Android app.

Select multiple documents and merge them into a new PDF. Extract a page range, turn images into a PDF or rotate a document's pages. The app also includes compression options, a PDF reader and tools for searching document text.

Save a copy using Android's file picker or share the resulting document with another app. Large or protected files may require additional processing or interaction.

The available functions and compatibility must be confirmed against the actual Android release build.

## Publication blockers — not part of approved Store copy

- [ ] **Data Safety / privacy:** Source declares Google Mobile Ads, Firebase AI, App Check, `INTERNET` and other networking dependencies. Verify actual release-only SDK behavior, OCR/text flows, traffic, retention and any document upload; never assert all processing is offline or that no data is collected merely from source.
- [ ] **Advertising:** Test banner/interstitial behavior, applicable UMP consent, revocation/privacy options and `app-ads.txt` using real ad/test configurations. SDK code exists; Play approval does not.
- [ ] **Identity:** Owner must confirm package `com.aistudio.pdfunifier.bkmwzq`, namespace `com.example`, app name, release key continuity and pricing/markets before publication.
- [ ] **Final artifact:** Verify target SDK, merged Android manifest, AAB hash, signing fingerprint, package identity, 16 KB requirements where applicable and exact-source CI.
- [ ] **Device/Store:** Test merge/split/rotate/images/compression, encrypted PDFs, OCR reader, file saves and sharing on real Android devices; capture screenshots from actual build; owner approves copy/legal policy and completes Play Console.

**All applicable Release Kit gates remain `NOT_VERIFIED`.** Store text presence cannot prove release readiness.

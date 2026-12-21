# PDF Unifier — collaudo Android prima di Play (da eseguire)

Solo dati sintetici, una build con provenienza verificata e profili QA. Registrare
SHA, package, firma, modello/API, provider e risultato. Non installare il QA
unsigned e non sostituire un'installazione esistente con una firma diversa.

1. **SAF locale e provider remoto già disponibile**: scegli due PDF, riordina,
   unisci, salva copia, verifica conteggio/ordine e hash della copia risultante.
   Annulla separatamente selezione e salvataggio; prova provider non leggibile
   e revoca permesso: nessun risultato dichiarato o cronologia persa.
2. **PDF complessi**: genera un PDF multipagina misto testo/immagini/rotazione,
   una variante con password e un troncato sintetico. Esegui estrazione,
   rotazione, ricerca, segnalibri, OCR ed export testo. Verifica password
   errata/corretta, messaggio per PDF troncato e riapertura di pagine e copie.
3. **Memoria ed errori**: ripeti tre volte su un dispositivo QA con RAM limitata;
   ad ogni giro apri PDF lungo, scorri, comprimi immagini ad alta risoluzione e
   torna al lettore. Registra PSS/RSS e picco, assenza di OOM/ANR, cancellazione e
   pulizia delle copie temporanee; è solo evidenza QA, non Play Vitals.
4. **Persistenza**: riavvia l'app dopo avere creato cronologia e segnalibro;
   verifica separatamente backup di sistema/trasferimento. Non utilizzare dati
   personali e non confondere riapertura e ripristino.
5. **Store**: cattura Home, selezione, anteprima merge e lettore da questo
   candidato. Non generare screenshot di UX non realmente disponibile.

## Evidenza automatica riutilizzabile dopo #9 — 21/12/2026

La [CI Android](https://github.com/riccardopinato/PDF-Unifier/actions/runs/50711322546) ha passato i test JVM e la build Debug sullo SHA sorgente `e4ec00538019d2a0d4027ef96ee2fbc252712b09`, stesso albero del merge `3f9a4afc250ec113548917629e05ad2c5a9bd6e4`. Nessuna prova fisica SAF, OCR, backup o Play. L'[artefatto QA](https://github.com/riccardopinato/PDF-Unifier/actions/runs/50711322546/artifacts/17400523914) non è firmato né per distribuzione. Distinguere le impronte:

- **ZIP esterno:** 36.317.340 byte, SHA-256 `e104d05f9dbf6514a3b0e59351558b11cef5402f04fc06601c32eaedf80d6ee5`.
- **AAB interno:** 36.766.904 byte, SHA-256 `4fe1806f872b561dfd5c9a08222fec30d36cb6da6b2ed3580c2ad7bcc356b333`. CRC ZIP e impronta AAB verificati dai byte, coerenti con `unsigned-receipt.json` e `dex-report.json`. Package `com.aistudio.pdfunifier.bkmwzq`, target 36 come da receipt, R8 mapping presente, due DEX per 11.617.844 byte non compressi.
- **16 KiB, controllo statico parziale:** le sei librerie ARM64/x86_64 hanno tutti i 18 segmenti ELF `PT_LOAD` allineati e congruenti a 16 KiB. Le due librerie OCR a 32 bit (ARMv7/x86) restano a 4 KiB. I dati non attestano l'allineamento ZIP degli split finali, l'avvio su dispositivo 16 KiB o il bundle firmato commerciale.
- **#8 resta un esperimento separato:** non attribuire a main le rimozioni Firebase AI/App Check o la riduzione DEX osservate lì. La parità del comportamento di OCR, avvio, SAF e annunci non è verificata; #9 non la dimostra.
- **Privacy:** il [link HTTPS già presente nella scheda](https://pdfunifierpro.blogspot.com/p/privacy-policy.html) ha ancora restituito HTTP 404. Serve un URL approvato, leggibile senza accesso, da collegare e verificare in-app; nessuna pubblicazione o modifica di URL eseguita.

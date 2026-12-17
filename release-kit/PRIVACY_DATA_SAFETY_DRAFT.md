# PDF Unifier — bozza privata per privacy / Data Safety

**NON APPROVATA — non compilare la scheda pubblica da questo documento.**
Inventario sorgente `f8d3c27bba3456a718a6a31cc6373bfcad5ab903`.
Titolare, recapito pubblico, data di efficacia e retention: da confermare.

**IT — testo di base da finalizzare.** L'app utilizza i documenti o le immagini
che scegli per eseguire le operazioni richieste. Può usare copie temporanee, e
conservare sul dispositivo la cronologia dei risultati, i segnalibri e la
posizione di lettura. Puoi salvare una copia dove preferisci o condividerla con
un'app o un provider scelto da te. I servizi scelti hanno le proprie regole.
Il backup Android può dipendere dalle impostazioni e dal dispositivo. Prima
del rilascio confermeremo quali dati includere nel backup, i dati trattati
dagli SDK e le opzioni di privacy disponibili.

**EN — text to finalize.** The app uses the documents or images you select for
the operations you request. It can use temporary copies and keep result
history, bookmarks and reading position on your device. You can save a copy
to a location of your choice or share it with another app or provider you
select. Those services have their own policies. Android backup may depend on
your settings and device. Before release we will confirm which data is backed
up, SDK data handling, and privacy options.

| Flusso | Evidenza sorgente | Prova/decisione prima di dichiarare |
|---|---|---|
| PDF/immagini, immagini scansionate, testo OCR | SAF, PDFBox e ML Kit; staging in cache, salvataggi PDF/testo tramite provider o MediaStore; FileProvider non esportato | Usare solo fixture, controllare traffico e SDK del binario; non presumere upload né promettere assenza assoluta di traffico. |
| Cronologia e lettura | SQLite per cronologia, store di segnalibri/posizioni in storage app | Backup abilitato e regole XML scheletro; verificare separatamente cloud e trasferimento, sul candidato. Chiarire cancellazione cronologia rispetto ai file esportati. |
| Pubblicità e identificatori | SDK Google Mobile Ads, inizializzazione e caricamento banner; App ID del manifest di test | Verificare AdMob effettivo, SDK transitivi, ads/consenso UMP e opzioni privacy; nessun annuncio reale, nessuna dichiarazione dati per supposizione. |
| Firebase AI/App Check | Dipendenze Gradle presenti; nessuna chiamata a Firebase AI individuata nel Kotlin principale ispezionato | Verificare manifest e dipendenze release, inizializzazione/traffico e configurazione. La presenza SDK non conferma upload di documenti. |
| Informativa | Nell'app è referenziata `https://pdfunifierpro.blogspot.com/p/privacy-policy.html`, non confermata come pagina pubblica valida | Riccardo conferma titolare, indirizzo pubblico di supporto e URL; verificare contenuto, leggibilità senza login e apertura in-app. |

Riferimenti di valutazione: [Android Auto Backup](https://developer.android.com/identity/data/autobackup),
[AdMob e Data Safety](https://developers.google.com/admob/android/privacy/play-data-disclosure).

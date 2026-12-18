# PDF Unifier — bozza privata per privacy / Data Safety

**NON APPROVATA — bozza per riconciliazione interna, non trascrivere su Play Console.**
Inventario sorgente `f8d3c27bba3456a718a6a31cc6373bfcad5ab903`; prova binaria QA sotto.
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
| Informativa | Nell'app è referenziata `https://pdfunifierpro.blogspot.com/p/privacy-policy.html`, risponde HTTP 404 nella verifica del 17 dicembre 2026 | Riccardo conferma titolare, indirizzo pubblico di supporto e URL; verificare contenuto, leggibilità senza login e apertura in-app. |

Riferimenti di valutazione: [Android Auto Backup](https://developer.android.com/identity/data/autobackup),
[AdMob e Data Safety](https://developers.google.com/admob/android/privacy/play-data-disclosure).

## Riconciliazione sull'AAB QA (Fase 2)

Prova riusata: [candidato release-shaped non firmato](https://github.com/riccardopinato/PDF-Unifier/actions/runs/50100113165/artifacts/17139140809),
head `46c14f515d14a9a3abe37b66ae4ae655a84c72ab`, SHA-256 AAB
`b87e816da1a85669de1ba75600dbe5093e694e7367b7685fdb9be24610b92e01`.
Manifest compilato: `com.aistudio.pdfunifier.bkmwzq`, 1.0/code 1, min 24 / target 36.
Questa prova attesta il contenuto del bundle QA, non il suo comportamento su un
telefono, il traffico, il certificato commerciale o la conformità Play.

| Voce del questionario | Evidenza / stato | Risposta preparabile e condizione finale |
|---|---|---|
| Annunci | **SDK + percorso presenti.** GMA 23.6.0 dichiarato; app ID e unit banner/interstitial di test; `MobileAds.initialize` e richiesta banner nel flusso. Il manifest include Google AD_ID, AdServices AD_ID, ATTRIBUTION/TOPICS, INTERNET, ACCESS_NETWORK_STATE. | Non precompilare «nessun annuncio» in base al solo uso di ID di test. Confermare il modello commerciale e controllare la dipendenza effettivamente risolta, il traffico, eventuali adapter e gli ID della build finale. |
| Consenso pubblicitario | **Non verificato.** Non individuati flussi UMP nel codice app verificato: l'inizializzazione Ads e la richiesta non sono subordinate a un esito UMP mostrato dal sorgente. | Se la variante commerciale mostra annunci, implementare/verificare con ID di test: consenso richiesto, rifiuto, mancata rete, revoca/opzioni privacy e blocco delle richieste finché non consentite secondo la configurazione reale. Non attivare annunci reali. |
| Dati pubblicitari eventualmente trattati | **Da classificare sulla variante reale.** IP, identificatori dispositivo/account, interazioni e diagnostica sono categorie da riconciliare in base alla versione/uso dell'SDK. | La guida pubblica GMA descrive la versione più recente, non è una scheda autorevole per questa vecchia dipendenza. Verificare raccolta/condivisione/finalità e conservazione separatamente prima dell'invio. |
| Documenti, immagini e testo | **UI e sorgente.** SAF per file scelti dall'utente, elaborazione PDFBox, riconoscimento ML Kit, copie temporanee, salvataggio e condivisione esplicita tramite Android. Firebase AI/App Check sono dipendenze dichiarate; nessuna corrispondente chiamata AI osservata sul Kotlin principale. | Non usare «completamente offline» o «nessuna raccolta». Provare con documenti sintetici: rifiuto provider, salvataggio/annullo, separazione flussi documento e traffico SDK; verificare anche log/telemetria ML Kit e Firebase sulla variante finale. |
| Backup e rimozione | **Configurazione binaria.** `allowBackup=true`, riferimenti a due XML senza regole applicative specifiche. Cronologia SQLite e posizioni/segnalibri nell'area app. Android abilita comportamenti diversi per cloud e trasferimento, secondo trasporto/API/OEM. | Non dichiarare “solo su questo dispositivo” né eseguire un cambio retroattivo della policy senza prova di continuità dati. Provare due ripristini distinti con dati sintetici. Chiarire differenza tra rimozione dalla cronologia e cancellazione dei PDF esportati. |
| Foreground service | **Permesso transitivo** nel bundle; servizio AndroidX WorkManager presente, nessun tipo FGS riportato per quel servizio nel manifest osservato. | Né dichiarare FGS come funzione dell'app né escluderlo solo dal manifest sorgente: verificare invocazioni/SDK sul pacchetto finale. Non cambiare gate o dichiarazioni Console finché la verifica non è chiusa. |

Fonti primarie per rifinire le risposte: [GMA Data safety](https://developers.google.com/admob/android/privacy/play-data-disclosure),
[UMP Android](https://developers.google.com/admob/android/privacy),
[ML Kit Data Safety](https://developers.google.com/ml-kit/terms/data-disclosure),
[Firebase Android Data Disclosure](https://firebase.google.com/support/privacy/android-data-disclosure),
[regole Auto Backup](https://developer.android.com/identity/data/autobackup).

## Chiusura P0 pagina privacy: staging nel Legal Portal canonico

**Blocca la pubblicazione:** la voce Privacy nell'app invia al vecchio URL
Blogspot, verificato HTTP 404. Non sostituirlo con una preview, una pagina
GitHub raw o un URL inventato. Il valore pubblico del Release Kit resta
`null`, il codice del link per ora è invariato. Usare il
[Legal Portal App Factory](https://github.com/riccardopinato/App-Factory-Core/tree/main/release-kit/legal-portal)
come anteprima interna con riferimento a questo documento; il record rimane
`DRAFT_NOT_PUBLISHABLE`.

1. In staging: verificare l'anteprima del prodotto e l'assenza di asset remoti,
   tracker, indicizzazione e autorità di pubblicazione. Conservare il riferimento
   al documento e allo SHA verificato, senza duplicare template o hosting.
2. Una sola decisione proprietario: confermare titolare, contatto privacy/supporto,
   data di efficacia, trattamento effettivo SDK/backup/retention e percorso di
   approvazione. Nessuna credenziale richiesta. Mantenere tali campi null nel
   catalogo finché non autorizzato; staging non è un URL Play.
3. Solo dopo approvazione e deploy **separatamente autorizzato**: la pagina HTTPS
   definitiva deve rispondere 200 per accesso anonimo, mostrare la scheda PDF
   Unifier esatta con intestazione e contatto approvati, e non instradare a login,
   bozza o altro prodotto. Registrare URL, data/ora, body hash e revisione.
4. Solo poi sostituire l'URL nell'app e nel Release Kit tramite PR dedicata, e
   verificare l'apertura reale dall'app release e la corrispondenza in Console.
   NO-GO fino a evidenza completa. Nessun deploy o cambio runtime in questa fase.

### Nota di riconciliazione UI (Fase 3)

La scheda Informazioni evita affermazioni assolute «100% offline» o «mai
caricati» nelle 11 lingue effettivamente definite. Distingue trattamento
locale dei PDF, salvataggio/condivisione verso una destinazione scelta,
possibile uso di Internet per Google Mobile Ads e backup gestito da Android.
Non cambia il link Privacy storico, il consenso, gli SDK, SAF, la policy
Android Backup o la dichiarazione Data Safety; tale dichiarazione resta
non approvata. Il link indisponibile resta un gate di pubblicazione.

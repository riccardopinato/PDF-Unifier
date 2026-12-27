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
| Protezione PDF con password | Nel sorgente base `acfcc7e3d8511cff838c4df2b21bb47df785acca`, `lockPdf` usava PDFBox Android 2.0.27.0 con chiave 128 bit senza `setPreferAES(true)`: il default del [sorgente upstream esatto](https://github.com/TomRoush/PdfBox-Android/blob/45da92629dad5b3c9887eceefecc89a1423f5457/library/src/main/java/com/tom_roush/pdfbox/pdmodel/encryption/ProtectionPolicy.java#L32-L36) è RC4-128 (`V=2`, `R=3`), non AES. Il candidato mantiene password e permessi esistenti, imposta esplicitamente `setPreferAES(true)` e prevede AESV2 (`V=4`, `R=4`, lunghezza 128). | Esito fixture/artifact da verificare: encryption dictionary e filtri del PDF effettivamente prodotto, apertura con password corretta, rifiuto senza/con password errata, pagine/testo e sorgente intatti; mantenere leggibili i PDF RC4 precedenti. Nessuna attestazione di cifratura di cache, cronologia o altri file, né classificazione export o dichiarazione legale. |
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
| Consenso pubblicitario | **Evidenza storica del candidato QA sopra.** Non individuati flussi UMP nel codice app allora verificato: l'inizializzazione Ads e la richiesta non erano subordinate a un esito UMP mostrato dal sorgente. Per lo stato sorgente successivo vedere il delta in fondo; il consenso reale resta non verificato. | Se la variante commerciale mostra annunci, implementare/verificare con ID di test: consenso richiesto, rifiuto, mancata rete, revoca/opzioni privacy e blocco delle richieste finché non consentite secondo la configurazione reale. Non attivare annunci reali. |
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


## Delta sorgente — protezione richieste pubblicitarie (QA / ID di test)

Al sorgente `acfcc7e3d8511cff838c4df2b21bb47df785acca` risultano dichiarati
UMP 4.0.0, GMA 23.6.0 e PDFBox Android 2.0.27.0 in
`gradle/libs.versions.toml`. In `app/src/main/java/com/example/MainActivity.kt`
sono presenti l'aggiornamento UMP, l'eventuale form, le opzioni privacy e il
controllo `canRequestAds()`. Questa verifica sorgente non sostituisce la
prova binaria storica sopra e non conferma il comportamento reale degli SDK.
Gli ID pubblicitari di test non diventano ID commerciali. Al primo ingresso in primo piano della Activity, dopo una nuova richiesta
di aggiornamento UMP e il completamento senza errore dell'eventuale form,
l'app può inizializzare GMA soltanto quando `canRequestAds()` lo consente.
Gli errori, il consenso non aggiornato, le callback obsolete e la chiusura
della Activity bloccano le richieste. La proprietà del gate è esclusiva
a livello di processo anche in presenza di più istanze Activity; il nuovo
proprietario invalida immediatamente banner e interstitial precedenti, e
attende la conclusione effettiva di un eventuale flusso UMP già in corso.
Ogni nuova richiesta verifica anche il valore corrente del SDK e richiede
una Activity in primo piano. L’apertura del form UMP e l’inizializzazione
GMA sono rinviate mentre la Activity è in background; una richiesta UMP
che non può ancora presentare il form termina senza autorizzare annunci
e viene ripetuta al rientro. La pausa scarta gli annunci e invalida le
callback precedenti anche dopo la ripresa. Eccezioni sincrone GMA bloccano
le richieste applicative fino a un nuovo tentativo esplicito; non attestano
la terminazione di eventuali attività interne del SDK. Durante
la modifica delle opzioni, i banner vengono distrutti e gli interstitial
scartati prima di riaprire il form. In caso di errore/indisponibilità rimangono utilizzabili le
funzioni PDF; la voce localizzata in Informazioni permette di ritentare.
Questo controllo è deliberatamente più conservativo del riuso di un
consenso precedente in caso di rete mancante.

La configurazione del manifest rinvia la misurazione GMA all'inizializzazione
esplicita. Non dimostra assenza di traffico o raccolta degli SDK: UMP deve
contattare Google per l'aggiornamento; dipendenze/manifest unificato e traffico
restano da verificare. Test automatici del gate non equivalgono a UMP reale,
validazione della CMP o configurazione commerciale. Prima di ogni variante
commerciale verificare account/ID, messaggi pubblicati, EEA/UK/CH, opzioni
privacy, rifiuto, revoca, errori, annunci e Data Safety con prove reali.
Nessuno stato release o gate viene promosso.

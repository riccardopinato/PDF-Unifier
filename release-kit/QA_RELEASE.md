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

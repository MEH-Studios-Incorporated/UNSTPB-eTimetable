# eTimetable pe scurt

Pentru conducerea FAIMA și pentru cei care hotărăsc cum este folosit
sistemul în universitate. Fără detalii tehnice; acelea sunt în
[deploy.md](../deploy.md), pentru IT.

## Ce este

- O aplicație pentru telefon, pentru studenții FAIMA: orarul, profesorii,
  anunțurile și evenimentele facultății, și fără internet. Pe Android este
  gata; cea pentru iPhone este scrisă și urmează să fie testată pe telefoane.
- Un server, instalat și ținut de universitate. Pe el sunt orarul,
  anunțurile, evenimentele și conturile studenților.
- Un panou de administrare în browser, pe același server, pentru
  secretariat: orarul fiecărui semestru, anunțurile, evenimentele și
  problemele de orar semnalate de studenți
  ([ghidul panoului](administrare.md)).
- O pagină publică la adresa serverului, de unde studenții iau aplicația.

## Cine ce face

| Cine | Ce |
| --- | --- |
| Facultatea | Pune orarul, publică anunțurile și evenimentele, răspunde la problemele de orar, face conturile din panou. |
| IT-ul universității | Instalează serverul, îi dă o adresă (de exemplu `orar.faima.upb.ro`) cu HTTPS, îl ține pornit și face backupuri. |
| Multimedia Entertainment Hub (MEH) | Dezvoltă aplicația și serverul, publică versiunile noi și le repară. |

## Unde sunt datele

Toate datele sunt pe serverul universității, în baza lui de date. MEH nu are
acces la server și nici la date. Un acces de suport pentru MEH, ca să
ajutăm când ceva nu merge, nu există încă; când va exista, îl vor porni și
opri administratorii universității, iar fiecare folosire va apărea în
jurnalul panoului.

Despre studenți serverul păstrează ce scriu ei la crearea contului (nume,
email, telefon), grupa sau materiile alese, limba și, cât sunt conectați,
codul telefonului pentru notificări. Nimic din ce scriu nu este verificat:
aplicația este un instrument, nu un registru oficial. Nu păstrează
locația, contactele sau ce fac studenții în aplicație.

Din universitate ies doar două lucruri:

- Notificările pentru anunțuri și evenimente noi trec prin Firebase Cloud
  Messaging de la Google, cu titlul și primele rânduri.
- Serverul întreabă în fiecare oră pe GitHub, unde MEH publică versiunile,
  dacă a apărut una nouă.

## Conturile din panou

- Administrator: tot, inclusiv conturile, conturile studenților și
  jurnalul.
- Editor: semestre, orar, anunțuri, evenimente și problemele de orar.
- IT: starea serverului și partea de sistem a jurnalului; nu vede datele
  facultății sau ale studenților.

Fiecare persoană are contul ei. Se poate cere autentificarea în doi pași
pentru toți. Jurnalul arată cine a schimbat ce și când, iar intrările lui
nu pot fi șterse din panou.

## Versiunile noi

MEH hotărăște când apare o versiune nouă. Serverul o ia singur, în cel
mult o oră și ceva: face întâi o copie a bazei de date, construiește
versiunea nouă și trece pe ea. Dacă versiunea nouă nu pornește, rămâne pe
cea veche. Fiecare actualizare, reușită sau nu, apare în jurnalul
panoului. IT-ul universității poate opri actualizările automate.

Când o versiune nouă a serverului nu mai merge cu aplicațiile vechi,
aplicația le cere studenților să o actualizeze.

## Ce trebuie de la universitate

- Un calculator mereu pornit, cu Linux sau Windows, pentru server și baza
  lui de date.
- O adresă pentru el, cu certificat HTTPS.
- Backupuri regulate ale bazei de date, păstrate pe alt calculator.
- Cel puțin doi administratori în panou, ca unul să-l poată ajuta pe
  celălalt dacă își pierde parola. Dacă niciunul nu se mai poate conecta,
  IT-ul dă accesul înapoi de pe calculatorul serverului.

## Toate ghidurile

Lista lor este în [docs/README.md](../README.md).

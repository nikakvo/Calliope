// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Generated from the word lists of "wymowa" in https://github.com/adamo1139/mikolai-tts-tyci
// (Apache License 2.0): do not edit by hand.
package com.nikakvo.calliope.text

/** Polish words the rules read wrong, and word lists of the number rules. "|" parts two letters, "ˈ" marks the stress. */
internal object PolishTables {
    private fun map(s: String) = s.split(';').associate { it.substringBefore('=') to it.substringAfter('=') }
    private fun set(s: String) = s.split(' ').toSet()

    val words = map(
        "rzeczpospolita=rzeczpoˈspolita;rzeczypospolitej=rzeczypoˈspolitej;uniwersytet=uniˈwersytet;opera=ˈopera;okej=oˈkej;ok=oˈkej;aha=aˈha;hej=hej;" +
        "tarzan=tar|zan;erzac=er|zac;mierzić=mier|zić;ateusz=ate|usz;ateizm=ate|izm;ateista=ate|ista;kofeina=kofe|ina;weekend=łikend;weekendy=łikendy;" +
        "weekendu=łikendu;weekendzie=łikendzie;e-mail=imejl;email=imejl;mail=mejl;maila=mejla;maile=mejle;iphone=ajfon;google=gugl;facebook=fejsbuk;" +
        "youtube=jutub;netflix=netfliks;twitter=tłiter;windows=łindołs;wi-fi=łifi;wifi=łifi;online=onlajn;show=szoł;hobby=hobbi;jazz=dżez;pizza=pica;pizzy=picy;" +
        "pizzę=picę;pizzeria=picerja;cappuccino=kapuczino;latte=late;toffi=tofi;manager=menedżer;menedżer=menedżer;laptop=laptop;smartphone=smartfon;" +
        "software=softłer;hardware=hardłer;playlista=plejlista;selfie=selfi;shakespeare=szekspir;chopin=szopen;chopina=szopena;washington=łoszington;york=jork;" +
        "new=nju;chicago=szikago;hollywood=holiłud;harry=hari;jack=dżek;john=dżon;george=dżordż;michael=majkel;william=łiljam;james=dżejms;steve=stiw;elon=ilon;" +
        "bill=bil;joe=dżo;taylor=tejlor;bayern=bajern;monachium=monachjum;london=london;paris=pari",
    )
    val stems = map(
        "zmarzl=zmar|zl;marzn=mar|zn;marzł=mar|zł;odzwierciedl=od|zwierciedl;odzysk=od|zysk;odznacz=od|znacz;odznak=od|znak;odzwycz=od|zwycz;nadzwycz=nad|zwycz;" +
        "nadzor=nad|zor;nadzór=nad|zór;podzwrotnik=pod|zwrotnik;podzbior=pod|zbior;podzbiór=pod|zbiór;odżyw=od|żyw;nadżer=nad|żer;podżeg=pod|żeg;odżegn=od|żegn;" +
        "odzew=od|zew;odzywa=od|zywa;odzywk=od|zywk",
    ).toList()
    val antepenultimate = set(
        "afryk akustyk ameryk botanik ceramik cybernetyk dydaktyk dynamik elektronik elektryk epik estetyk etyk fizjonomik fizyk fonetyk genetyk gimnastyk " +
        "grafik gramatyk harmonik informatyk klinik korsyk kronik krytyk lingwistyk liryk logik logistyk matematyk mechanik metafizyk mozaik muzyk optyk panik " +
        "plastyk polityk pragmatyk praktyk problematyk publicystyk republik retoryk robotyk semantyk statystyk symbolik taktyk technik tematyk turystyk",
    )
    val unstressed = set("a aż bez bo by ci czy dla do gdy go i je ją ku lecz lub mi mu na nad ni nie no o od po pod przed przez przy się spod u w we więc z za ze znad zza że")
    val letters = map("a=a;ą=ą;b=be;c=ce;ć=cie;d=de;e=e;ę=ę;f=ef;g=gie;h=ha;i=i;j=jot;k=ka;l=el;ł=eł;m=em;n=en;ń=eń;o=o;ó=u;p=pe;q=ku;r=er;s=es;ś=eś;t=te;u=u;v=fau;w=wu;" +
        "x=iks;y=igrek;z=zet;ź=ziet;ż=żet")
    val acronyms = map(
        "nato=nato;zus=zus;nik=nik;gus=gus;pesel=pesel;ufo=ufo;lot=lot;pis=pis;krus=krus;nask=nask;pap=pap;pan=pan;ok=oˈkej;covid=kowid;unesco=unesko;nasa=nasa;" +
        "fifa=fifa;uefa=uefa;it=aj|ˈti;ai=a|ˈi;usa=u|es|ˈa",
    )
    /** Noun forms after 1, 2 to 4, 5 and more, a fraction. */
    val units = map(
        "km/h=kilometr na godzinę,kilometry na godzinę,kilometrów na godzinę,kilometra na godzinę;km=kilometr,kilometry,kilometrów,kilometra;" +
        "kg=kilogram,kilogramy,kilogramów,kilograma;cm=centymetr,centymetry,centymetrów,centymetra;mm=milimetr,milimetry,milimetrów,milimetra;" +
        "ml=mililitr,mililitry,mililitrów,mililitra;min=minuta,minuty,minut,minuty;m=metr,metry,metrów,metra;g=gram,gramy,gramów,grama;" +
        "l=litr,litry,litrów,litra;h=godzina,godziny,godzin,godziny;s=sekunda,sekundy,sekund,sekundy;" +
        "°C=stopień Celsjusza,stopnie Celsjusza,stopni Celsjusza,stopnia Celsjusza;°=stopień,stopnie,stopni,stopnia;gr=grosz,grosze,groszy,grosza;" +
        "tys.=tysiąc,tysiące,tysięcy,tysiąca;mln=milion,miliony,milionów,miliona;mld=miliard,miliardy,miliardów,miliarda",
    ).mapValues { it.value.split(',') }
    val currencies = map(
        "zł=złoty,złote,złotych,złotego,grosz,grosze,groszy;pln=złoty,złote,złotych,złotego,grosz,grosze,groszy;€=euro,euro,euro,euro,cent,centy,centów;" +
        "eur=euro,euro,euro,euro,cent,centy,centów;euro=euro,euro,euro,euro,cent,centy,centów;\$=dolar,dolary,dolarów,dolara,cent,centy,centów;" +
        "usd=dolar,dolary,dolarów,dolara,cent,centy,centów",
    ).mapValues { it.value.split(',') }
    val abbreviations = map(
        "m.in.=między innymi;np.=na przykład;itd.=i tak dalej;itp.=i tym podobne;tj.=to jest;tzn.=to znaczy;tzw.=tak zwany;ok.=około;ul.=ulica;al.=aleja;" +
        "pl.=plac;os.=osiedle;nr=numer;godz.=godzina;dr=doktor;prof.=profesor;mgr=magister;inż.=inżynier;hab.=habilitowany;św.=święty;ks.=ksiądz;ds.=do spraw;" +
        "wg=według;ws.=w sprawie;cdn.=ciąg dalszy nastąpi;pt.=pod tytułem;jw.=jak wyżej;zob.=zobacz;por.=porównaj;wyd.=wydanie;tel.=telefon;str.=strona;" +
        "woj.=województwo;pow.=powiat;gm.=gmina;im.=imienia;gen.=generał;płk=pułkownik;kpt.=kapitan;mjr=major;pkt=punkt;art.=artykuł;ust.=ustęp;poz.=pozycja;" +
        "zł=złotych;tys.=tysięcy;mln=milionów;mld=miliardów;proc.=procent",
    )
    val institutions = set(
        "akademia akademii biblioteka biblioteki centrum dom domu fundacja fundacji gimnazjum instytut instytutu liceum muzeum park parku plac placu stadion " +
        "stadionu szkole szkoła szkoły szkołę szpital szpitala teatr teatru ulica ulicy uniwersytet uniwersytetu",
    )
    val feminine = set(
        "babciami babcie bramkami bramki butelkami butelki ciociami ciocie cyframi cyfry części częściami córkami córki dobami doby drogami drogi drużynami " +
        "drużyny dziewczynami dziewczyny fakturami faktury firmami firmy godzinami godziny grupami grupy gwiazdkami gwiazdki herbatami herbaty kartami karty " +
        "kategoriami kategorie kawami kawy klasami klasy kobietami kobiety książkami książki lekcjami lekcje liczbami liczby liniami linie literami litery " +
        "matkami matki metodami metody milami mile minutami minuty nagrodami nagrody nocami noce nogami nogi odpowiedzi odpowiedziami opcjami opcje osobami " +
        "osoby partiami partie połowami połowy rodzinami rodziny rzeczami rzeczy ręce rękami rękoma salami sale sekundami sekundy siostrami siostry sprawami " +
        "sprawy stronami strony szklankami szklanki szkołami szkoły sztukami sztuki tabletkami tabletki ulicami ulice umowami umowy wersjami wersje wiadomości " +
        "wiadomościami zmianami zmiany złotówkami złotówki łyżkami łyżki żonami żony",
    )
    /** Number words: genitive, dative, instrumental, locative. */
    val cases = map(
        "dwa=dwóch,dwóm,dwoma,dwóch;dwie=dwóch,dwóm,dwiema,dwóch;trzy=trzech,trzem,trzema,trzech;cztery=czterech,czterem,czterema,czterech;" +
        "sto=stu,stu,stoma,stu;dwieście=dwustu,dwustu,dwustoma,dwustu;pięć=pięciu,pięciu,pięcioma,pięciu;sześć=sześciu,sześciu,sześcioma,sześciu;" +
        "siedem=siedmiu,siedmiu,siedmioma,siedmiu;osiem=ośmiu,ośmiu,ośmioma,ośmiu;dziewięć=dziewięciu,dziewięciu,dziewięcioma,dziewięciu;" +
        "dziesięć=dziesięciu,dziesięciu,dziesięcioma,dziesięciu;jedenaście=jedenastu,jedenastu,jedenastoma,jedenastu;" +
        "dwanaście=dwunastu,dwunastu,dwunastoma,dwunastu;trzynaście=trzynastu,trzynastu,trzynastoma,trzynastu;" +
        "czternaście=czternastu,czternastu,czternastoma,czternastu;piętnaście=piętnastu,piętnastu,piętnastoma,piętnastu;" +
        "szesnaście=szesnastu,szesnastu,szesnastoma,szesnastu;siedemnaście=siedemnastu,siedemnastu,siedemnastoma,siedemnastu;" +
        "osiemnaście=osiemnastu,osiemnastu,osiemnastoma,osiemnastu;dziewiętnaście=dziewiętnastu,dziewiętnastu,dziewiętnastoma,dziewiętnastu;" +
        "dwadzieścia=dwudziestu,dwudziestu,dwudziestoma,dwudziestu;trzydzieści=trzydziestu,trzydziestu,trzydziestoma,trzydziestu;" +
        "czterdzieści=czterdziestu,czterdziestu,czterdziestoma,czterdziestu;pięćdziesiąt=pięćdziesięciu,pięćdziesięciu,pięćdziesięcioma,pięćdziesięciu;" +
        "sześćdziesiąt=sześćdziesięciu,sześćdziesięciu,sześćdziesięcioma,sześćdziesięciu;" +
        "siedemdziesiąt=siedemdziesięciu,siedemdziesięciu,siedemdziesięcioma,siedemdziesięciu;" +
        "osiemdziesiąt=osiemdziesięciu,osiemdziesięciu,osiemdziesięcioma,osiemdziesięciu;" +
        "dziewięćdziesiąt=dziewięćdziesięciu,dziewięćdziesięciu,dziewięćdziesięcioma,dziewięćdziesięciu;trzysta=trzystu,trzystu,trzystoma,trzystu;" +
        "czterysta=czterystu,czterystu,czterystoma,czterystu;pięćset=pięciuset,pięciuset,pięciuset,pięciuset;" +
        "sześćset=sześciuset,sześciuset,sześciuset,sześciuset;siedemset=siedmiuset,siedmiuset,siedmiuset,siedmiuset;" +
        "osiemset=ośmiuset,ośmiuset,ośmiuset,ośmiuset;dziewięćset=dziewięciuset,dziewięciuset,dziewięciuset,dziewięciuset",
    ).mapValues { it.value.split(',') }
}

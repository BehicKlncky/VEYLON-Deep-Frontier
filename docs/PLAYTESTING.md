# Playtesting VEYLON: Deep Frontier

Thank you for trying the game. This guide is for players, and you need no programming to
follow it. It says how to switch on a small record of your play, where to find it
afterwards, what to send, and which questions we would like answered.

In short:

1. Switch on the **playtest journal** in the game's options.
2. Play as you normally would.
3. Send the `playtest` folder and your answers to the questions at the end.

## What the playtest journal is

It is a plain text file on your own computer. While it is on, the game adds a line to it
when something worth knowing happens, for example when you search a cupboard, sleep, get
hurt or die. You can open the file in Notepad or TextEdit and read every word of it.

**It is off until you switch it on, and nothing is ever sent.** The game has no code that
could send it. The file stays where it is until you send it to somebody yourself.

It is not the journal on the city map (`M`), which lists your missions and is always there.

| It holds | It does not hold |
| --- | --- |
| The game's version, and the date and time (in UTC) at which you began and stopped playing | Your name, or the name of your computer or account |
| The world: city or wilderness, Survival or Creative, its seed as a number (if you typed a whole number as the seed, that number), and which save slot it is in | The names or places of files and folders on your computer |
| Where in the game's world things happened: the district and the position | Words you typed as a seed, or any other text you typed |
| What hurt you and how much, and what killed you | What you say, your screen, your mouse or your keys |
| The containers you searched, and what kind they were | Anything about other programs |
| Food, water, health and tiredness each morning in the game, and how much food and clean water you carry then; food and water again when you die | |
| Sleep, refuges, missions, requests, the radio relay or the beacon | |
| Saves and how long they took, and the kind of error if the game crashed | |

A line looks like this:

```text
death day=2 time=09:10 play=944 cause=veilbound area=residential place=none at=140,41,-22 food=60 water=51
```

It says that on the second day at ten past nine, after 944 seconds of play, one of the
Veilbound killed the player in the residential district.

If you type a whole number as the seed of a new world, that number is in the file. Do not use a
phone number, a birthday or anything else private there. If you type words, the game makes a
number from them, and only that number is in the file.

The journal does not change the game. The same things happen with it on or off.

## Before you start

If you do not have the game yet, download it from
[the project's releases page](https://github.com/BehicKlncky/VEYLON-Deep-Frontier/releases).
Take the file whose name ends as in this table:

| Your computer | The file ends in |
| --- | --- |
| Windows 10 or 11 | `windows-x64.zip` |
| Mac with an Apple chip | `macos-arm64.zip` |
| Mac with an Intel processor | `macos-x64.zip` |

To see which Mac you have, open the Apple menu and choose **About This Mac**. It names either
a chip, such as Apple M2, or an Intel processor.

**On Windows**, extract the whole ZIP archive first, to a place of your own such as
Documents or the Desktop, and start `Veylon.exe` from the extracted `Veylon` folder.

- Do not start it from inside the ZIP window. Windows then uses a temporary folder: the game
  may not start, and what it saves there can be lost.
- Do not put it in `Program Files`. The game may not be allowed to write files there.

**On a Mac**, double-click the archive to extract it, then open `Veylon.app`. The game is not
signed with an Apple certificate, so macOS may refuse to open it the first time. If it does:

1. Close the warning. Do not choose to move the app to the Trash.
2. Open **System Settings → Privacy & Security** and scroll down to the line about Veylon.
3. Click **Open Anyway** there, and confirm with your password if macOS asks for it.
4. Open `Veylon.app` again. After that it opens like any other app.

## Switch the journal on

1. Start the game. On the title screen choose **AUTOSAVE**, or press `A`.
2. Click the row **Playtest journal** until it says **On**.
3. Press **APPLY**, or `F5`. The title screen then says **Autosave and journal settings
   applied.** If you leave with BACK or `Esc` instead, nothing changes.

You can also do this while you play: press `Esc` to pause, then `A`. The journal then begins
at that moment.

The game remembers your choice, so you do this only once. If you later move to a new version
on Windows, in a new folder, switch it on again there.

If the options say **The journal could not be written here, so it has stopped.**, the game
could not write in its folder. Close it. On Windows, move the whole `Veylon` folder to
Documents or the Desktop. Check that the disk is not full, then start the game and switch the
journal on again.

To switch the journal off, set the same row to **Off** and press APPLY. It stops at once. If
the options then say **The journal's choice could not be stored. It holds until you close the
game.**, the game could not change its settings file, and the journal will be on again the
next time you start it. Move the folder as above, or press APPLY again later. You may delete the
`playtest` folder whenever the game is closed.

## Play

Play the way you would if nobody had asked you to. There is no right way, and getting stuck
or dying early tells us as much as doing well.

- **The world we ask about** is a new one in **the abandoned city**, in **Survival**. The
  journal works in the wilderness and in Creative too, and we keep those apart.
- **How long:** half an hour is already useful, and one to two hours at a time is best. A day
  in the game lasts 15 minutes, less when you sleep through the night, so an hour shows four
  days or more.
- **How often:** if you can, go on with the same world on two or three different days. Some
  questions only have an answer after several days in the game, and one of them is how long
  the old radio relay takes.
- If something annoys, confuses or surprises you, write it down when it happens. The journal
  knows what you did but not what you thought.
- Leave the game through its menu when you can. If it crashes, the journal is still there:
  send it, and say what you were doing.

## Find the files

The files are in a folder called `playtest`:

| File | What it is |
| --- | --- |
| `journal.txt` | The newest part |
| `journal-1.txt`, `journal-2.txt` | Older parts. They appear only after a lot of play, when the first file is full |

Together they never grow beyond 3 MB. After that the oldest part is dropped.

### Windows

Open the `Veylon` folder you extracted, the one with `Veylon.exe` in it. The `playtest`
folder is there, beside the folder `saves`.

### Mac

The folder is in your Library, which macOS hides:

1. In the Finder, open the menu **Go** and choose **Go to Folder…** (Shift-Command-G).
2. Paste this line and press Return:

   ```text
   ~/Library/Application Support/VEYLON Deep Frontier
   ```

3. The `playtest` folder is there, beside the folder `saves`.

### If you run the game from its source code

On Windows, `.\gradlew.bat run` puts the `playtest` folder in the project folder. On a Mac it
goes to the same place as above. If you start the JAR file yourself on Windows, look in the
folder you started it from.

### If the folder is missing

- **Is the journal on?** Look at the row **Playtest journal** in the AUTOSAVE options. The
  game makes the folder when you switch the journal on, and not before.
- **Did you press APPLY?** Choosing On and going back with `Esc` leaves the journal off.
- **Did you start the game from a shortcut (Windows)?** The files then go to the folder the
  shortcut names. Right-click the shortcut, choose **Properties** and look at **Start in**.
- **Did you start it from inside the ZIP window (Windows)?** Extract the archive, start the
  game from the extracted folder and switch the journal on there.
- **Do you have more than one copy of the game?** Look beside the `Veylon.exe` you started.
- **Still nothing?** Search your computer for `journal.txt`. If that finds nothing either,
  send your answers without it and say so. They are useful on their own.

## Send it

1. Close the game.
2. Copy the questions below into a message or a text file and write your answers under them.
3. Make one file of the `playtest` folder, so that nothing is forgotten. On Windows,
   right-click it and choose **Compress to ZIP file**, or **Send to → Compressed (zipped)
   folder** on Windows 10. On a Mac, Control-click it and choose **Compress "playtest"**.
4. Send both to **the person who invited you**, in whatever way you usually write to them.

If nobody invited you and you would still like to help, open an issue on
[the project's GitHub page](https://github.com/BehicKlncky/VEYLON-Deep-Frontier/issues) and
attach the files there. You need a GitHub account for that, and **everything in an issue is
public**: anyone can read your answers, download the files and see your account's name. Read
the files first, and leave out what you do not want to share.

You need not send your saves. If something went wrong in your world, we may ask you for one.

## The questions

Copy everything in the box. The first six matter most. Short answers are fine, and so is
leaving one out.

```text
VEYLON: Deep Frontier - playtest answers

Version of the game (in the name of the file you downloaded):
Windows, Mac with an Apple chip, or Mac with Intel:
City or wilderness, Survival or Creative:
Is the playtest folder attached (yes / no):


THE SIX MAIN QUESTIONS

1. Did you ever worry about food or water? When was that? Was the worry
   exciting, or was it a chore?

   Answer:


2. About how many buildings did you search on a normal day in the game?
   Was that too many, too few or about right?

   Answer:


3. Did the danger around your first refuge feel fair? What was the first
   thing that hurt you or killed you?

   Answer:


4. When you sent the call over the radio relay, had somebody given you the
   relay's codes, or did your radio have to hunt the band without them? If
   it hunted, was the long wait a fair price for doing without the codes?
   (If you did not get that far, say so.)

   Answer:


5. On how many different days did you play, in real life? How far did you
   get with the radio relay?

   Answer:


6. Where were you stuck, or not sure what to do next?

   Answer:


ONLY IF IT HAPPENED TO YOU

7. Did the heat of the industrial yards by day, or a cold night, hurt you?
   Did you understand why?

   Answer:


8. Did you die in an explosion? Could you see clearly afterwards what had
   happened? If it was your own bomb, did it reach further than you expected?

   Answer:


9. Did fire look and hurt the way you expected?

   Answer:


10. If you shot at people with a bow or a gun, did the hits feel right?

   Answer:


11. NEW FRONTIER shows a seed for the new world. If you typed one or rolled
    a new one, did it do what you expected?

   Answer:


ANYTHING ELSE

What did you like best? What would make you stop playing? Did anything
break?

   Answer:

```

Thank you. Your answers and your journal are what the next balance changes will be based on.

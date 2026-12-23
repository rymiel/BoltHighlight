# BoltHighlight

This project adds a command which highlights Bolt protections with a glowing outline, so you can locate them from a distance.

This is helpful for both moderators looking to get an overview of the protections of players in an area, and for players to pinpoint where their own protections are put.

This plugin depends on [Bolt](https://modrinth.com/plugin/bolt).

## Usage

/bolthightlight [radius] - Highlight your own protections  
/bolthightlight all [radius] - Highlight everyone's protections  
/bolthightlight player <names...> [radius] - Highlight protections of specific players  
/bolthightlight live [all|player ...] [radius] - Keep highlighting as you move  
/bolthightlight legend - Show what the colors mean  
/bolthightlight clear - Turn off the highlight  

/bolthighlight can be replaced with the alias /bh

## Permissions

bolthighlight.use: Allows highlighting your own nearby protections (defaults to allowed)  
bolthighlight.all: Allows highlighting all nearby protections, including those of other players (defaults to only OPs)  
bolthighlight.live: Allows live highlights, which stay active until turned off (defaults to only OPs)

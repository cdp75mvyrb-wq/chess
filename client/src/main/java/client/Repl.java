package client;

import chess.ChessGame;
import chess.ChessMove;
import chess.ChessPiece;
import chess.ChessPosition;
import model.GameData;
import result.LoginResult;
import result.RegisterResult;
import ui.BoardPrinter;
import websocket.messages.ErrorMessage;
import websocket.messages.LoadGameMessage;
import websocket.messages.NotificationMessage;
import websocket.messages.ServerMessage;

import static chess.ChessGame.TeamColor.*;
import static ui.EscapeSequences.*;

import java.net.ConnectException;
import java.util.*;

public class Repl implements ServerMessageObserver {
    private final ServerFacade facade;
    private String authToken = null;
    private String username = null;
    private ArrayList<GameData> lastListedGames = new ArrayList<>();
    private ChessGame currentGame;
    private ChessGame.TeamColor playerColor;
    private Integer currentGameID;
    private String serverUrl;
    private client.WebSocketCommunicator ws;

    public Repl(String serverUrl) {
        this.serverUrl = serverUrl;
        facade = new ServerFacade(serverUrl);
    }

    public void run() {
        System.out.println(SET_TEXT_BOLD +
                SET_TEXT_COLOR_IVORY +
                "\nWelcome to CS 240 Chess!\n" +
                SET_TEXT_COLOR_SAGE +
                SET_TEXT_ITALIC +
                RESET_TEXT_BOLD_FAINT +
                "\n- Type 'help' to get started -\n" +
                RESET_TEXT_ITALIC);
        Scanner scanner = new Scanner(System.in);
        while (true) {
            printPrompt();
            String result = eval(scanner.nextLine());
            if (result.equals("quit")) {
                break;
            }
            System.out.println(result);
        }
    }

    private void printPrompt() {
        if (authToken == null) {
            System.out.print(SET_TEXT_COLOR_RED +
            "[LOGGED OUT] >> " +
            RESET_TEXT_COLOR);
        }
        else if (currentGameID == null) {
            System.out.print(SET_TEXT_COLOR_GREEN +
            "[LOGGED IN] >> " +
            RESET_TEXT_COLOR);
        } else if (playerColor == null) {
            System.out.print(SET_TEXT_COLOR_YELLOW +
                    "[OBSERVING] >> " +
                    RESET_TEXT_COLOR);
        } else {
            if (currentGame == null) {
                System.out.print(SET_TEXT_COLOR_MAGENTA +
                        "LOADING GAME ... " +
                        RESET_TEXT_COLOR);
            } else if (playerColor == currentGame.getTeamTurn()) {
                System.out.print(SET_TEXT_COLOR_GREEN +
                        "[YOUR TURN] >> " +
                        RESET_TEXT_COLOR);
            } else {
                System.out.print(SET_TEXT_COLOR_RED +
                        "[OPPONENT'S TURN] >> " +
                        RESET_TEXT_COLOR);
            }
        }
    }

    private String eval(String line) {
        String[] tokens = line.trim().split("\\s+");
        String commandWord = tokens[0].toLowerCase();
        String[] params = Arrays.copyOfRange(tokens, 1, tokens.length);
        try {
            //logged out
            if (authToken == null) {
                return switch (commandWord) {
                    case "register" -> "\n" + register(params) + "\n";
                    case "login" -> "\n" + login(params) + "\n";
                    case "quit" -> "quit";
                    default -> "\n" + help();
                };
            }
            //in game
            if (currentGameID != null) {
                return evalGameplay(commandWord, params);
            }
            //logged in
            else {
                return switch (commandWord) {
                    case "logout" -> "\n" + logout() + "\n";
                    case "create" -> "\n" + create(params) + "\n";
                    case "list" -> "\n" + list();
                    case "join" -> "\n" + join(params) + "\n";
                    case "observe" -> "\n" + observe(params) + "\n";
                    case "quit" -> "quit";
                    default -> "\n" + help();
                };
            }
        }
        catch (NumberFormatException e) {return "\nGame number must be a number\n";}
        catch (ConnectException e) {return SET_TEXT_COLOR_RED +
                "\nCould not reach the server\n" +
                RESET_TEXT_COLOR +
                "\nPlease check your connection and try again\n";}
        catch (Exception e) {return "\n" + e.getMessage() + "\n";}
    }

    private String evalGameplay(String commandWord, String[] params) throws Exception {
        return switch (commandWord) {
            case "leave" -> leave();
            case "resign" -> resign();
            case "redraw" -> redraw();
            case "highlight" -> highlight(params);
            case "move" -> move(params);
            default -> "\n" + help();
        };
    }

    private String move(String[] input) throws Exception {
        if (input.length == 2 || input.length == 3) {
            ChessPosition from = parsePosition(input[0]);
            ChessPosition to = parsePosition(input[1]);
            ChessPiece.PieceType promo = input.length == 3 ? parsePromo(input[2]) : null;
            if (from == null || to == null || promo == ChessPiece.PieceType.PAWN) {
                return "\nIncorrect formatting\nType 'help' to see correct format\n";
            }
            ws.makeMove(authToken, currentGameID, new ChessMove(from, to, promo));
            return "";
        }
        return "\nIncorrect formatting\nType 'help' to see correct format\n";
    }

    private ChessPiece.PieceType parsePromo(String input) {
        String inputLower = input.toLowerCase();
        return switch (inputLower) {
            case "q" -> ChessPiece.PieceType.QUEEN;
            case "r" -> ChessPiece.PieceType.ROOK;
            case "b" -> ChessPiece.PieceType.BISHOP;
            case "n" -> ChessPiece.PieceType.KNIGHT;
            default -> ChessPiece.PieceType.PAWN;
        };
    }

    private String highlight(String[] input) {
        if (input.length != 1) {return "\nIncorrect formatting\nType 'help' to see correct format\n";}
        ChessPosition position = parsePosition(input[0]);
        if (position == null) {return "\nIncorrect formatting\nType 'help' to see correct format\n";}
        if (currentGame.getBoard().getPiece(position) == null) {
            return "\nYour input is an empty square\nType 'help' to see correct format\n";
        }
        Collection<ChessMove> legalMoves = currentGame.validMoves(position);
        legalMoves.add(new ChessMove(position, position, null));
        Set<ChessPosition> legalPositions = new HashSet<>();
        for (ChessMove move : legalMoves) {
            legalPositions.add(move.getEndPosition());
        }
        return BoardPrinter.draw(currentGame.getBoard(), perspective(), legalPositions);
    }

    private ChessPosition parsePosition(String input) {
        if (input.length() != 2) {return null;}
        char col = Character.toLowerCase(input.charAt(0));
        char row = input.charAt(1);
        if (col < 'a' || col > 'h' || row < '1' || row > '8') {return null;}
        return new ChessPosition(row - '0', col - 'a' + 1);
    }

    private String redraw() {
        return BoardPrinter.draw(currentGame.getBoard(), perspective());
    }

    private String resign() throws Exception {
        if (playerColor == null) {return "\nYou cannot resign as an observer\n";}
        System.out.println(SET_TEXT_COLOR_RED
                + "\nAre you sure you would like to resign? [y/n]\n"
                + RESET_TEXT_COLOR);
        Scanner scanner = new Scanner(System.in);
        String input = scanner.nextLine();
        switch (input) {
            case "y" -> {
                ws.resign(authToken, currentGameID);
                return "";
            }
            case "n" -> {return SET_TEXT_COLOR_YELLOW
                    + "\nReturning to gameplay\n"
                    + RESET_TEXT_COLOR;}
            default -> {
                System.out.println("\nIncorrect input formatting\n");
                resign();
                return "";
            }
        }
    }

    private String leave() throws Exception {
        ws.leave(authToken, currentGameID);
        this.currentGameID = null;
        this.playerColor = null;
        this.currentGame = null;
        this.ws = null;
        return "\nYou have left the game\n";
    }

    private String observe(String[] params) throws Exception {
        if (params.length != 1) {
            return "Incorrect formatting\nFormat: observe <ID>\nType 'list' to see possible games to observe";
        }
        int id = Integer.parseInt(params[0]);
        if (id < 1 || id > lastListedGames.size()) {
            return "Game number does not exist\nType 'list' to see possible games to observe";
        }
        GameData game = lastListedGames.get(id - 1);
        this.ws = new WebSocketCommunicator(this.serverUrl, this);
        currentGameID = game.gameID();
        ws.connect(this.authToken, game.gameID());
        return String.format("Observing game %s", id);
    }

    private String join(String[] params) throws Exception {
        if (params.length != 2) {
            return "Incorrect formatting\nFormat: join <ID> [WHITE|BLACK]\nType 'list' to see possible games to join";
        }
        int id = Integer.parseInt(params[0]);
        if (id < 1 || id > lastListedGames.size()) {
            return "Game number does not exist\nType 'list' to see possible games to join";
        }
        GameData game = lastListedGames.get(id - 1);
        String color = params[1].toUpperCase();
        if (!color.equals("WHITE") && !color.equals("BLACK")) {
            return "Color must be WHITE or BLACK";
        }
        facade.joinGame(authToken, color, game.gameID());
        this.ws = new WebSocketCommunicator(this.serverUrl, this);
        currentGameID = game.gameID();
        playerColor = ChessGame.TeamColor.valueOf(color);
        ws.connect(this.authToken, game.gameID());
        return String.format("Joined as %s", playerColor);
    }

    private String list() throws Exception {
        this.lastListedGames = new ArrayList<>(facade.listGames(authToken).games());
        if (lastListedGames.isEmpty()) {return "- NO CURRENT ACTIVE GAMES -\n";}
        StringBuilder out = new StringBuilder();
        out.append("- CURRENT ACTIVE GAMES -\n");
        int index = 1;
        for (GameData game : lastListedGames) {
            out.append(index).append(": ").append(game.gameName()).append("\n");
            out.append("   White: ").append(formatPlayer(game.whiteUsername())).append("\n");
            out.append("   Black: ").append(formatPlayer(game.blackUsername())).append("\n");
            index += 1;
        }
        return out.toString();
    }

    private String formatPlayer(String username) {
        return username == null
                ? SET_TEXT_COLOR_GREEN + "OPEN" + RESET_TEXT_COLOR
                : SET_TEXT_COLOR_RED + username + RESET_TEXT_COLOR;
    }

    private String create(String[] params) throws Exception {
        if (params.length != 1) {return "Incorrect formatting\nFormat: create <NAME>";}
        facade.createGame(authToken, params[0]);
        return "Created game '" + params[0] + "'\nType 'list' to see active games";
    }

    private String logout() throws Exception {
        facade.logout(authToken);
        this.authToken = null;
        return "Logged out of " + this.username + "'s session";
    }

    private String login(String[] params) throws Exception {
        if (params.length != 2) {return "Incorrect login formatting\nFormat: login <USERNAME> <PASSWORD>";}
        LoginResult result = facade.login(params[0], params[1]);
        this.authToken = result.authToken();
        this.username = result.username();
        return SET_TEXT_ITALIC +
                SET_TEXT_COLOR_LIGHT_GREY +
                "Logged in as: " +
                RESET_TEXT_ITALIC +
                SET_TEXT_COLOR_WHITE +
                result.username() +
                RESET_BG_COLOR;
    }

    private String register(String[] params) throws Exception {
        if (params.length != 3) {
            return "Incorrect register formatting\nFormat: register <USERNAME> <PASSWORD> <EMAIL>";
        }
        RegisterResult result = facade.register(params[0], params[1], params[2]);
        this.authToken = result.authToken();
        this.username = result.username();
        return "Registered and logged in as " + result.username();
    }

    private String help() {
        String out = SET_TEXT_COLOR_BLUE + """
                register <USERNAME> <PASSWORD> <EMAIL> - create an account
                login <USERNAME> <PASSWORD> - play chess
                quit - exit chess program
                help - see possible commands
                """ +
                RESET_TEXT_COLOR;
        String in = SET_TEXT_COLOR_BLUE + """
                create <NAME> - chess game
                join <ID> [WHITE|BLACK] - chess game
                observe <ID> - chess game
                logout - exit user session
                quit - exit chess program
                help - see possible commands
                """ +
                RESET_TEXT_COLOR;
        String player = SET_TEXT_COLOR_BLUE + """
                redraw - redraw board
                highlight <POSITION> - show legal moves for a piece
                move <FROM> <TO> [Q|R|B|N] - make a move
                - (add a piece to promote a pawn (e.g. move e7 e8 q)) -
                resign - forfeit game
                leave - leave game
                help - see possible commands
                """ +
                RESET_TEXT_COLOR;
        String observer = SET_TEXT_COLOR_BLUE + """
                redraw - redraw board
                highlight <POSITION> - show legal moves for a piece
                leave - leave game
                help - see possible commands
                """ +
                RESET_TEXT_COLOR;
        if (authToken == null) {return out;}
        else if (currentGameID == null) {return in;}
        else {
            if (playerColor == null) {return observer;}
            else {return player;}
        }
    }

    private ChessGame.TeamColor perspective() {
        return this.playerColor == null ? WHITE : playerColor;
    }

    public void notify(ServerMessage message) {
        switch (message.getServerMessageType()) {
            case LOAD_GAME -> {
                this.currentGame = ((LoadGameMessage) message).getGame();
                System.out.println("\n" + BoardPrinter.draw(this.currentGame.getBoard(), perspective()));
                printPrompt();
            }
            case NOTIFICATION -> {
                System.out.println("\n" + "\n" +
                        SET_TEXT_COLOR_YELLOW +
                        ((NotificationMessage) message).getNotification() + "\n");
                printPrompt();
            }
            case ERROR -> {
                System.out.println("\n"  + "\n" + SET_TEXT_COLOR_RED + ((ErrorMessage) message).getError() + "\n");
                printPrompt();
            }
        }
    }
}

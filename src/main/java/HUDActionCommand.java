/**
 * A HUDActionCommand represents something the HUD can do
 * as a result of text typed into the Console/HUD.
 */
public interface HUDActionCommand {
    /**
     * Perform the command
     */
    String execute(String[] cmd);

    /**
     * (Optionally) help for this command line function
     */
    default String help(String[] cmd) {
        return "?";
    }
}
